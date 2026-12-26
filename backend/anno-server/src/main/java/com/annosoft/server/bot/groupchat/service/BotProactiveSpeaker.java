package com.annosoft.server.bot.groupchat.service;

import com.annosoft.redis.config.AnnoRedisProperties;
import com.annosoft.server.bot.groupchat.config.GroupChatProperties;
import com.annosoft.server.bot.groupchat.config.GroupChatSettings;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalTime;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * 主动说话（群聊被动漏斗之外唯一的主动出口）：定时唤醒对各已知群依次过条件闸——
 * ① 群窗口内有他人发言（冷场不打扰，也让安静自然延续）→ ② 同群主动间隔 →
 * ③ 概率掷骰（说话时刻离散随机，不像整点报时）→ ④ 复用 {@link BotGroupGate}
 * （冷却/限流/日配额，主动发言与被动回复同样记账）→ AI 自决是否插话。
 * <p>
 * 静默时段（proactive-quiet-hours）内整轮跳过；群聊总开关 group.enabled 关闭时本模块不动。
 * dry-run 群沿用既有约定：决策照走、回复只打日志、闸门与间隔均不记账（调试期可连续观察）。
 * 决策产出后的发送出口复用 {@link BotGroupChatService#deliverReply}（文字/语音/表情/dry-run
 * 统一处理），发送成功经回调记主动间隔——别人回复这句会命中现有 REPLY 触发，主动与被动闭环。
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "anno.onebot", name = "enabled", havingValue = "true")
public class BotProactiveSpeaker {

    private final BotGroupChatService chatService;
    private final BotGroupChatStore store;
    private final BotGroupGate gate;
    private final GroupChatSettings settings;
    private final BotGroupDecisionTracer tracer;
    private final StringRedisTemplate redis;
    private final String prefix;

    /**
     * bot 自身 QQ 号：主动说话没有事件来源，由事件入口调 {@link #rememberSelf} 从群消息缓存
     */
    private volatile long selfId;

    public BotProactiveSpeaker(BotGroupChatService chatService, BotGroupChatStore store,
                               BotGroupGate gate, GroupChatSettings settings,
                               BotGroupDecisionTracer tracer,
                               StringRedisTemplate redis, AnnoRedisProperties redisProperties) {
        this.chatService = chatService;
        this.store = store;
        this.gate = gate;
        this.settings = settings;
        this.tracer = tracer;
        this.redis = redis;
        this.prefix = redisProperties.keyPrefix();
    }

    /**
     * 已缓存的 bot 自身 QQ 号（未收到过群消息/重启初期为 0）
     */
    public long selfId() {
        return selfId;
    }

    /**
     * 事件入口调用：缓存 bot 自身 QQ 号（重启后收到首条群消息即恢复可用；
     * 收到过消息之前定时任务本就不该说话——没有上下文也不知道自己是谁）
     */
    public void rememberSelf(long selfId) {
        if (selfId > 0 && this.selfId == 0) {
            this.selfId = selfId;
        }
    }

    /**
     * fixedDelay 语义：上一轮走完（含 AI 调用的秒级阻塞）再计时下一轮，天然不重入。
     * 单群失败不拖垮整轮（外部依赖 Redis/HTTP，逐群兜底）
     */
    @Scheduled(fixedDelayString = "${anno.onebot.group.proactive-check-seconds:300}", timeUnit = TimeUnit.SECONDS)
    public void tick() {
        GroupChatProperties props = settings.current();
        // 静默时段每轮解析（配置中心热改即时跟随；解析开销可忽略，周期本身分钟级）
        if (selfId == 0 || !props.enabled() || !props.proactiveEnabled()
                || inQuietHours(LocalTime.now(), parseQuietHours(props.proactiveQuietHours()))) {
            return;
        }
        for (long groupId : store.knownGroups()) {
            try {
                trySpeak(groupId);
            } catch (Exception e) {
                log.error("主动说话失败: groupId={}", groupId, e);
            }
        }
    }

    private void trySpeak(long groupId) {
        GroupChatProperties props = settings.current();
        if (!store.hasRecentOtherMessages(groupId, props.contextWindowMinutes())) {
            return; // 群冷场：不叫醒 AI（省 token），安静有自然的延续
        }
        if (!intervalPassed(groupId)
                || ThreadLocalRandom.current().nextDouble() >= props.proactiveProbability()) {
            return;
        }
        if (!gate.evaluate(groupId).passed()) {
            return; // 冷却/限流/日配额拦截，拦截原因已由闸门打日志
        }
        BotDecisionOutcome decision = chatService.proactiveDecision(groupId, selfId);
        boolean dryRun = props.dryRunGroups().contains(groupId);
        if (!decision.isReply()) {
            if (decision.isSilent()) {
                log.info("主动说话 AI 决策不回应: groupId={}", groupId);
            }
            tracer.proactive(groupId, selfId, dryRun, decision, null);
            return; // NO_REPLY 不记账不发送
        }
        // 发送出口（剥标记/dry-run/语音/文字/表情补发/记账落库）与被动回复共用 deliverReply；
        // 发送成功才记主动间隔（回调时机在闸门记账之后）
        BotDeliveryResult delivery = chatService.deliverReply(groupId, selfId, decision.reply(), "主动说话", null,
                dryRun, () -> rememberSpeak(groupId));
        tracer.proactive(groupId, selfId, dryRun, decision, delivery);
    }

    /**
     * 同群两次主动发言的最小间隔：key 生命周期 = 间隔时长，存在即仍在间隔内。
     * dry-run 不记账（与闸门约定一致）
     */
    private boolean intervalPassed(long groupId) {
        return !Boolean.TRUE.equals(redis.hasKey(intervalKey(groupId)));
    }

    private void rememberSpeak(long groupId) {
        redis.opsForValue().set(intervalKey(groupId), "1",
                Duration.ofMinutes(settings.current().proactiveMinIntervalMinutes()));
    }

    /**
     * 静默时段判断（支持跨零点如 22:00-06:00；起止相等视为未配置）
     */
    private static boolean inQuietHours(LocalTime now, LocalTime[] quiet) {
        LocalTime quietStart = quiet[0];
        LocalTime quietEnd = quiet[1];
        if (quietStart.equals(quietEnd)) {
            return false;
        }
        return quietStart.isBefore(quietEnd)
                ? !now.isBefore(quietStart) && now.isBefore(quietEnd)
                : !now.isBefore(quietStart) || now.isBefore(quietEnd);
    }

    private static LocalTime[] parseQuietHours(String spec) {
        try {
            String[] parts = spec.split("-");
            return new LocalTime[]{LocalTime.parse(parts[0].trim()), LocalTime.parse(parts[1].trim())};
        } catch (Exception e) {
            log.warn("proactive-quiet-hours 配置无效: {}，回退 00:00-08:00", spec);
            return new LocalTime[]{LocalTime.MIDNIGHT, LocalTime.of(8, 0)};
        }
    }

    private String intervalKey(long groupId) {
        return prefix + "onebot:grp-pro:" + groupId;
    }
}
