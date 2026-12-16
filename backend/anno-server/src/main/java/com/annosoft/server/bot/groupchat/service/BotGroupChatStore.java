package com.annosoft.server.bot.groupchat.service;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.annosoft.onebot.event.OneBotEvent;
import com.annosoft.redis.config.AnnoRedisProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.annosoft.server.bot.vision.service.BotVisionDescriber;

/**
 * 群聊上下文存储（Redis，与私聊完全隔离）：每群一个 List 存 {sender, text, ts}，
 * key = {@code anno:onebot:grp-ctx:<groupId>}；另有一个 Set 记 bot 自己发出的群消息 id
 * （{@code anno:onebot:grp-ids:<groupId>}），供「回复了 bot 的消息」触发判定。
 * <p>
 * bot 自己的发言也进上下文（显示为「你」）——否则模型不知道刚说过什么，会自我矛盾；
 * 读出时按「最近 X 分钟 + 最多 N 条」双约束过滤（时间衰减的活人感关键），并渲染
 * [HH:mm] 昵称: 文本 行格式（截图/照片 CQ 换可读占位、有视觉转述带描述，表情类图片整段剥除
 * 不留占位——无信息量不进上下文，剥完为空的消息整行跳过；其余 CQ 剥除、单条截断）。
 */
@Component
public class BotGroupChatStore {

    /**
     * 单条消息进 prompt 的最大长度（群聊有人发长文，截断保 token）
     */
    private static final int MAX_TEXT_LENGTH = 200;

    /**
     * CQ image 段整体（参数区交给 {@link BotVisionDescriber#renderImage} 解析）
     */
    private static final Pattern CQ_IMAGE = Pattern.compile("\\[CQ:image,([^]]*)]");

    /**
     * 其余 CQ 段剥除（上下文给模型看人话，不看协议标记）
     */
    private static final Pattern CQ_OTHER = Pattern.compile("\\[CQ:[^\\]]+]");

    /**
     * json 段（NapCat 接收侧把音乐卡片等 ark 一律转 json 段，data 为转义后的 ark JSON）
     */
    private static final Pattern CQ_JSON = Pattern.compile("\\[CQ:json,data=([^]]*)]");

    /**
     * 上下文 List 的滑动过期（30 分钟没人说话即清空）
     */
    private static final Duration CONTEXT_TTL = Duration.ofMinutes(30);

    /**
     * bot 群消息 id 的保留时长（reply 触发判定窗口）
     */
    private static final Duration OWN_MESSAGE_TTL = Duration.ofHours(24);

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final StringRedisTemplate redis;
    private final String prefix;
    /**
     * vision 关闭时为 null，图片渲染退 [图片] 占位
     */
    private final BotVisionDescriber visionDescriber;

    public BotGroupChatStore(StringRedisTemplate redis, AnnoRedisProperties redisProperties,
                             ObjectProvider<BotVisionDescriber> visionDescriber) {
        this.redis = redis;
        this.prefix = redisProperties.keyPrefix();
        this.visionDescriber = visionDescriber.getIfAvailable();
    }

    /**
     * 群成员消息进上下文（text 为可读文本：合并转发已拉取展开；渲染时再剥 CQ 码）。
     * 群 id 顺带进已知群集合，作为主动说话模块的候选群来源
     */
    public void appendMember(OneBotEvent.GroupMessage event, String text) {
        redis.opsForSet().add(knownGroupsKey(), String.valueOf(event.groupId()));
        append(contextKey(event.groupId()), event.sender().displayName(), text, false, event.time());
    }

    /**
     * bot 自己的群发言进上下文（渲染为「你」）
     */
    public void appendAssistant(long groupId, String reply) {
        append(contextKey(groupId), "", reply, true, Instant.now().getEpochSecond());
    }

    /**
     * 记录 bot 发出的群消息 id（24h 窗口内可被 reply 触发判定命中）
     */
    public void rememberOwnMessage(long groupId, long messageId) {
        String key = ownMessageKey(groupId);
        redis.opsForSet().add(key, String.valueOf(messageId));
        redis.expire(key, OWN_MESSAGE_TTL);
    }

    /**
     * 该消息 id 是否为 bot 自己发的（reply 触发判定）
     */
    public boolean isOwnMessage(long groupId, long messageId) {
        return Boolean.TRUE.equals(redis.opsForSet().isMember(ownMessageKey(groupId), String.valueOf(messageId)));
    }

    /**
     * 渲染群聊记录：最近 X 分钟内最多 N 条，行格式 [HH:mm] 昵称: 文本
     */
    public String snapshot(long groupId, int maxMessages, int windowMinutes) {
        java.util.List<String> lines = redis.opsForList().range(contextKey(groupId), 0, -1);
        if (lines == null || lines.isEmpty()) {
            return "";
        }
        long windowStart = Instant.now().getEpochSecond() - windowMinutes * 60L;
        StringBuilder sb = new StringBuilder();
        int kept = 0;
        for (int i = lines.size() - 1; i >= 0 && kept < maxMessages; i--) {
            JSONObject obj = JSONUtil.parseObj(lines.get(i));
            long ts = obj.getLong("ts", 0L);
            if (ts < windowStart) {
                continue;
            }
            String rendered = truncate(renderCq(obj.getStr("text", "")));
            if (rendered.isBlank()) {
                continue; // 纯表情/纯协议段消息剥完无内容：不留空行，不占 maxMessages 额度
            }
            String sender = obj.getBool("self", false) ? "你" : obj.getStr("sender", "?");
            String time = HH_MM.format(java.time.LocalDateTime.ofInstant(Instant.ofEpochSecond(ts), ZoneId.systemDefault()));
            sb.insert(0, "[" + time + "] " + sender + ": " + rendered + "\n");
            kept++;
        }
        return sb.toString();
    }

    /**
     * 已知群 id（每条群消息事件累计，Set 无界但群数量天然极小）；
     * 是否「最近活跃」由调用方结合 {@link #hasRecentOtherMessages} 判断
     */
    public java.util.Set<Long> knownGroups() {
        java.util.Set<String> members = redis.opsForSet().members(knownGroupsKey());
        if (members == null || members.isEmpty()) {
            return java.util.Set.of();
        }
        return members.stream()
                .map(Long::parseLong)
                .filter(id -> id > 0)
                .collect(java.util.stream.Collectors.toSet());
    }

    /**
     * 对话流动性快照（闲聊插话节流用）：bot 上次发言后他人消息条数 + bot 上次发言时刻
     */
    public record ChatterFlow(int humanMessages, long lastAssistantAt) {
    }

    /**
     * 自 bot 上一次发言以来的对话流动性（闲聊插话节流用）。
     * List 尾部是最新消息，向前扫描遇到 bot 自己的发言即停止——bot 说完话之后的
     * 他人消息数与 bot 发言时刻一并返回；bot 从未发言/已滚出上下文时条数为窗口内
     * 全部他人消息、时刻为 0（时间门槛自然放行）。纯读操作，不新增 Redis 状态
     */
    public ChatterFlow flowSinceLastAssistant(long groupId, int windowMinutes) {
        java.util.List<String> lines = redis.opsForList().range(contextKey(groupId), 0, -1);
        if (lines == null || lines.isEmpty()) {
            return new ChatterFlow(0, 0);
        }
        long windowStart = Instant.now().getEpochSecond() - windowMinutes * 60L;
        int count = 0;
        for (int i = lines.size() - 1; i >= 0; i--) {
            JSONObject obj = JSONUtil.parseObj(lines.get(i));
            if (obj.getLong("ts", 0L) < windowStart) {
                break;
            }
            if (obj.getBool("self", false)) {
                return new ChatterFlow(count, obj.getLong("ts", 0L));
            }
            count++;
        }
        return new ChatterFlow(count, 0);
    }

    /**
     * 窗口内是否有他人（非 bot）发言：群冷场时主动说话模块直接跳过，不叫醒 AI（省 token，
     * 也让安静自然延续）。List 尾部是最新消息，遇到过期条目即可停止
     */
    public boolean hasRecentOtherMessages(long groupId, int windowMinutes) {
        java.util.List<String> lines = redis.opsForList().range(contextKey(groupId), 0, -1);
        if (lines == null || lines.isEmpty()) {
            return false;
        }
        long windowStart = Instant.now().getEpochSecond() - windowMinutes * 60L;
        for (int i = lines.size() - 1; i >= 0; i--) {
            JSONObject obj = JSONUtil.parseObj(lines.get(i));
            long ts = obj.getLong("ts", 0L);
            if (ts < windowStart) {
                return false;
            }
            if (!obj.getBool("self", false)) {
                return true;
            }
        }
        return false;
    }

    private void append(String key, String sender, String text, boolean self, long unixSeconds) {
        String json = JSONUtil.createObj()
                .set("sender", sender)
                .set("text", text)
                .set("self", self)
                .set("ts", unixSeconds)
                .toString();
        redis.opsForList().rightPush(key, json);
        redis.opsForList().trim(key, -50, -1);
        redis.expire(key, CONTEXT_TTL);
    }

    /**
     * 渲染 CQ 码：音乐卡片换「[音乐:歌名]」、图片段换可读占位（有视觉转述时带描述，bot 才「看得懂」图），
     * 其余段剥除
     */
    private String renderCq(String text) {
        text = renderMusic(text);
        Matcher image = CQ_IMAGE.matcher(text);
        if (!image.find()) {
            return CQ_OTHER.matcher(text).replaceAll("").trim();
        }
        StringBuilder sb = new StringBuilder();
        image.reset();
        while (image.find()) {
            String params = image.group(1);
            // 表情类图片无信息量：整段剥除不进上下文（连占位都不留，用户拍板）；截图/照片走 vision 转述。
            // 静态判据不依赖 vision 开关——模块关闭时表情同样剥除
            String placeholder = BotVisionDescriber.isSticker(params) ? ""
                    : visionDescriber == null ? "[图片]" : visionDescriber.renderImage(params);
            image.appendReplacement(sb, Matcher.quoteReplacement(placeholder));
        }
        image.appendTail(sb);
        return CQ_OTHER.matcher(sb).replaceAll("").trim();
    }

    /**
     * 音乐卡片识别：NapCat 接收侧把音卡 ark 转成 [CQ:json,data=...]，view=music 时还原歌名占位，
     * bot 才「看得懂」群友分享的歌（非音乐 json 段返回空串，交由后续 CQ_OTHER 剥除，行为同从前）
     */
    private static String renderMusic(String text) {
        if (!text.contains("[CQ:json,")) {
            return text;
        }
        Matcher m = CQ_JSON.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String title = musicTitle(m.group(1));
            m.appendReplacement(sb, Matcher.quoteReplacement(title == null ? "" : "[音乐:" + title + "]"));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * 解析转义后的 ark JSON，view=music 时取 meta.music.title；非音乐/解析失败返回 null
     */
    private static String musicTitle(String escapedData) {
        try {
            JSONObject ark = JSONUtil.parseObj(unescapeCq(escapedData));
            if (!"music".equals(ark.getStr("view"))) {
                return null;
            }
            JSONObject meta = ark.getJSONObject("meta");
            JSONObject music = meta == null ? null : meta.getJSONObject("music");
            String title = music == null ? null : music.getStr("title");
            return title == null || title.isBlank() ? null : title;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * CQ 码反转义（OneBot 11 规则）：数字转义在前、&amp; 最后（同 BotMessageRecorder/BotVisionDescriber）
     */
    private static String unescapeCq(String value) {
        return value.replace("&#91;", "[")
                .replace("&#93;", "]")
                .replace("&#44;", ",")
                .replace("&amp;", "&");
    }

    private static String truncate(String text) {
        return text.length() <= MAX_TEXT_LENGTH ? text : text.substring(0, MAX_TEXT_LENGTH) + "…";
    }

    private String contextKey(long groupId) {
        return prefix + "onebot:grp-ctx:" + groupId;
    }

    private String ownMessageKey(long groupId) {
        return prefix + "onebot:grp-ids:" + groupId;
    }

    private String knownGroupsKey() {
        return prefix + "onebot:grp-known";
    }
}
