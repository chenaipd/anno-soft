package com.annosoft.server.bot.imagegen.service;

import com.annosoft.onebot.client.OneBotClient;
import com.annosoft.redis.config.AnnoRedisProperties;
import com.annosoft.server.bot.imagegen.config.BotImageGenSettings;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.annosoft.server.bot.groupchat.service.BotGroupChatStore;
import com.annosoft.server.bot.BotTypingPauser;
import com.annosoft.server.bot.record.service.BotMessageRecorder;

/**
 * AI 画图管道（[DRAW:描述] 标记 → 生图 → 补发）：
 * <ul>
 *   <li>拆分：AI 回复里的 [DRAW:描述] 标记 → （纯文本, prompt）。提供方未就绪时同样剥离
 *       （人格预设文本可能残留标记），只是不再发送；标记必须配一句话，剥空视为沉默
 *       （与 [STICKER]/[VOICE] 同口径，由调用方的空文本检查兜住）；</li>
 *   <li>每日上限：生图按张计费，每群每日超过 daily-limit-per-group 静默不画。生成前
 *       INCR 预约额度（Lua 原子），并发同群不会超发；生成失败的额度不返还（防重试风暴）；</li>
 *   <li>补发：文字回复发出后异步（虚拟线程 imggen-）生成，成功作为独立第二条消息发图——
 *       url 结果直发直链、bytes 结果转 base64://（QQ.app 沙箱读不了项目目录，同表情库口径）；
 *       附属消息不过闸门（文字回复已记账），发送失败只落库 failed；dry-run 不调提供方。</li>
 * </ul>
 */
@Slf4j
@Service
@ConditionalOnProperty(prefix = "anno.imagegen", name = "enabled", havingValue = "true")
@ConditionalOnBooleanProperty(prefix = "anno.onebot", name = "enabled")
public class BotImageGenService {

    /**
     * AI 表达「想画图」的标记（回复末尾单独一行；描述里可能含换行，DOTALL 兜住）
     */
    private static final Pattern DRAW_MARKER =
            Pattern.compile("\\[DRAW[:：](.*?)]", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /**
     * 上下文/落库里的画图占位词（bot 自己知道自己发过一张 AI 画的图）
     */
    private static final String CONTEXT_TOKEN = "[AI绘图]";

    /**
     * 落库/日志里 prompt 的留痕上限（字）
     */
    private static final int MAX_PROMPT_LOG = 150;

    /**
     * INCR 与首次 EXPIRE 必须 Lua 原子执行（同 {@link BotGroupGate}：两步间崩溃会留下永不过期的 key）
     */
    private static final DefaultRedisScript<Long> INCR_SCRIPT = new DefaultRedisScript<>("""
            local count = redis.call('incr', KEYS[1])
            if count == 1 then
                redis.call('expire', KEYS[1], ARGV[1])
            end
            return count
            """, Long.class);

    private final BotImageGenProvider provider;
    private final BotImageGenSettings settings;
    private final OneBotClient oneBotClient;
    private final BotMessageRecorder recorder;
    private final BotGroupChatStore store;
    private final StringRedisTemplate redis;
    private final String redisPrefix;

    public BotImageGenService(ObjectProvider<BotImageGenProvider> providers, BotImageGenSettings settings,
                              OneBotClient oneBotClient, BotMessageRecorder recorder,
                              BotGroupChatStore store, StringRedisTemplate redis,
                              AnnoRedisProperties redisProperties) {
        this.provider = providers.stream()
                .filter(p -> p.name().equals(settings.current().provider()))
                .findFirst().orElse(null);
        if (this.provider == null) {
            // 配置了未实现的 provider（阶段过渡态）或名字拼错：启动可用、功能静默降级，warn 留痕
            List<String> registered = providers.stream().map(BotImageGenProvider::name).toList();
            log.warn("画图提供方未就绪(画图功能降级关闭): anno.imagegen.provider={}, 已注册实现={}",
                    settings.current().provider(), registered);
        }
        this.settings = settings;
        this.oneBotClient = oneBotClient;
        this.recorder = recorder;
        this.store = store;
        this.redis = redis;
        this.redisPrefix = redisProperties.keyPrefix();
    }

    /**
     * 拆分结果：text 为剥标记后的纯文本；prompt 为 null 表示本次不画图（未就绪/无标记）
     */
    public record ReplyWithDraw(String text, String prompt) {
    }

    /**
     * 拆分 AI 回复：剥 [DRAW:描述] 标记（大小写不敏感、可多处，取首处描述）。
     * 未就绪或描述为空时 prompt 置 null（文本照常剥离，防止标记字面量进群/TTS）
     */
    public ReplyWithDraw split(String reply) {
        if (reply == null || !reply.contains("[")) {
            return new ReplyWithDraw(reply, null);
        }
        Matcher matcher = DRAW_MARKER.matcher(reply);
        boolean wants = matcher.find();
        String text = wants ? DRAW_MARKER.matcher(reply).replaceAll("").strip() : reply;
        if (!wants || !isReady()) {
            return new ReplyWithDraw(text, null);
        }
        String prompt = matcher.group(1) == null ? "" : matcher.group(1).strip();
        return prompt.isEmpty() ? new ReplyWithDraw(text, null) : new ReplyWithDraw(text, prompt);
    }

    /**
     * 提示词拼装开关：服务开且提供方已就绪才向 AI 宣告画画能力
     */
    public boolean isReady() {
        return provider != null;
    }

    /**
     * 提供方名（日志观测用；未就绪返回配置原值）
     */
    public String providerName() {
        return provider == null ? settings.current().provider() : provider.name();
    }

    /**
     * 文字回复成功后补发画图消息（独立第二条，同表情补发策略）。
     * dryRun 沿用调试约定：不调提供方（真实供应商也零费用），只打日志/落库 dry_run
     */
    public void sendCompanion(long groupId, long selfId, String prompt, boolean dryRun) {
        if (dryRun) {
            store.appendAssistant(groupId, CONTEXT_TOKEN);
            recorder.recordGroupOut(selfId, groupId, logContent(prompt), 0, BotMessageRecorder.STATUS_DRY_RUN);
            log.info("[dry-run] 画图未生成: groupId={}, prompt={}", groupId, prompt);
            return;
        }
        Thread.ofVirtual().name("imggen-").start(() -> generateAndSend(groupId, selfId, prompt));
    }

    private void generateAndSend(long groupId, long selfId, String prompt) {
        if (!reserveSlot(groupId)) {
            return; // 拦截原因已由 reserveSlot 打日志
        }
        BotImageGenProvider.ImageResult result;
        try {
            log.info("画图生成中: groupId={}, provider={}, prompt={}", groupId, providerName(), prompt);
            result = provider.generate(prompt);
        } catch (Exception e) {
            log.warn("画图生成异常(额度已消耗): groupId={}, prompt={}", groupId, prompt, e);
            result = null;
        }
        if (result == null) {
            recorder.recordGroupOut(selfId, groupId, logContent(prompt), 0, BotMessageRecorder.STATUS_FAILED);
            log.warn("画图生成失败(额度已消耗): groupId={}, prompt={}", groupId, prompt);
            return;
        }
        String sendCq = result.bytes() != null
                ? "[CQ:image,file=base64://" + Base64.getEncoder().encodeToString(result.bytes()) + "]"
                : "[CQ:image,file=" + escapeCq(result.url()) + "]";
        BotTypingPauser.beforeSticker(); // 文字发出后「把画好的图发出来」的间隔；占位图秒出时尤其需要
        Long messageId = oneBotClient.sendGroupMsg(groupId, sendCq);
        if (messageId == null) {
            recorder.recordGroupOut(selfId, groupId, recordContent(result), 0, BotMessageRecorder.STATUS_FAILED);
            log.warn("画图发送失败: groupId={}", groupId);
            return;
        }
        store.rememberOwnMessage(groupId, messageId);
        store.appendAssistant(groupId, CONTEXT_TOKEN);
        recorder.recordGroupOut(selfId, groupId, recordContent(result), messageId, BotMessageRecorder.STATUS_OK);
        log.info("画图已补发: groupId={}, provider={}, messageId={}", groupId, providerName(), messageId);
    }

    /**
     * 额度预约（生成前 INCR）：当日计数超过上限返回 false 并打日志。
     * key 带日期后缀跨天自然归零，TTL 86400 双保险（同群日配额写法）
     */
    private boolean reserveSlot(long groupId) {
        Long count = redis.execute(INCR_SCRIPT, List.of(quotaKey(groupId)), "86400");
        if (count != null && count > settings.current().dailyLimitPerGroup()) {
            log.info("画图拦截(每日上限 {}/{}): groupId={}", count, settings.current().dailyLimitPerGroup(), groupId);
            return false;
        }
        return true;
    }

    private String quotaKey(long groupId) {
        return redisPrefix + "onebot:grp-img:" + groupId + ":" + java.time.LocalDate.now();
    }

    /**
     * url 结果落库 CQ（轻量直链形态进 media_urls）；bytes 结果无直链，落 prompt 留痕
     */
    private String recordContent(BotImageGenProvider.ImageResult result) {
        if (result.bytes() != null) {
            return CONTEXT_TOKEN;
        }
        return "[CQ:image,file=imagegen,url=" + escapeCq(result.url()) + "]";
    }

    private static String logContent(String prompt) {
        String oneLine = prompt.replace('\n', ' ');
        return oneLine.length() <= MAX_PROMPT_LOG ? CONTEXT_TOKEN + " " + oneLine : CONTEXT_TOKEN + " " + oneLine.substring(0, MAX_PROMPT_LOG) + "…";
    }

    private static String escapeCq(String value) {
        return value.replace("&", "&amp;")
                .replace("[", "&#91;")
                .replace("]", "&#93;")
                .replace(",", "&#44;");
    }
}
