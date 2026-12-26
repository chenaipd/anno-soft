package com.annosoft.server.bot.trace;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 群聊 AI 决策追踪记录（三层漏斗 + 发送出口的结构化快照）。
 * <p>
 * 每条群消息（含未触发、被闸门拦下的）产出一条 trace：哪一层放行/拦下、AI 哨兵说了什么、
 * 耗时与 token、最终回复与标记（语音/表情/画图/音乐）。前端决策追踪页与实时群聊监看消费。
 * <p>
 * 字段刻意只用字符串/数字/布尔/Map，时间用 epoch 毫秒：trace 会同时进内存、Redis 列表与 SSE，
 * 要跨 Jackson 2（业务 JSON）与 Jackson 3（MVC/SSE）两套序列化，不带 java.time 最稳。
 */
public record BotDecisionTrace(
        String id,
        long time,
        Long messageLogId,
        String source,
        long groupId,
        String groupName,
        Long senderId,
        String senderName,
        String message,
        boolean dryRun,
        String triggerSignal,
        String triggerLabel,
        List<Layer> layers,
        String outcome,
        String outcomeLabel,
        String haltStage,
        String reply,
        String rawReply,
        ReplyMarkers markers,
        Long latencyMs,
        Usage usage,
        String error) {

    public static final String STAGE_TRIGGER = "trigger";
    public static final String STAGE_GATE = "gate";
    public static final String STAGE_THROTTLE = "throttle";
    public static final String STAGE_SENTINEL = "sentinel";
    public static final String STAGE_DELIVER = "deliver";

    private static final List<String> STAGE_ORDER = List.of(
            STAGE_TRIGGER, STAGE_GATE, STAGE_THROTTLE, STAGE_SENTINEL, STAGE_DELIVER);

    private static final Map<String, String> STAGE_TITLES = Map.of(
            STAGE_TRIGGER, "触发过滤",
            STAGE_GATE, "自保闸门",
            STAGE_THROTTLE, "闲聊节流",
            STAGE_SENTINEL, "AI 哨兵决策",
            STAGE_DELIVER, "发送出口");

    /**
     * 单层结果：status 取值 pass / block / skip / reply / silent / error / sent / dry_run / failed / empty
     */
    public record Layer(String key, String title, String status, String detail, Map<String, Object> meta) {
    }

    /**
     * 回复标记解析结果（对应 [VOICE:情绪] / [STICKER] / [DRAW:描述] / [MUSIC:歌名] / [SING:歌名]）
     */
    public record ReplyMarkers(boolean voice, String emotion, boolean sticker, String drawPrompt,
                               String musicQuery, String singQuery) {
    }

    /**
     * 本轮 AI 调用用量（取不到为 null）
     */
    public record Usage(Integer promptTokens, Integer completionTokens, Integer totalTokens, String model) {
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {

        private String id;
        private long time;
        private Long messageLogId;
        private String source = "group";
        private long groupId;
        private String groupName;
        private Long senderId;
        private String senderName;
        private String message;
        private boolean dryRun;
        private String triggerSignal = "NONE";
        private String triggerLabel = "";
        private final Map<String, Layer> layers = new LinkedHashMap<>();
        private String outcome = "";
        private String outcomeLabel = "";
        private String haltStage;
        private String reply;
        private String rawReply;
        private ReplyMarkers markers;
        private Long latencyMs;
        private Usage usage;
        private String error;

        public Builder id(String id) {
            this.id = id;
            return this;
        }

        public Builder time(long time) {
            this.time = time;
            return this;
        }

        public Builder messageLogId(Long messageLogId) {
            this.messageLogId = messageLogId;
            return this;
        }

        public Builder source(String source) {
            this.source = source;
            return this;
        }

        public Builder groupId(long groupId) {
            this.groupId = groupId;
            return this;
        }

        public Builder groupName(String groupName) {
            this.groupName = groupName;
            return this;
        }

        public Builder senderId(Long senderId) {
            this.senderId = senderId;
            return this;
        }

        public Builder senderName(String senderName) {
            this.senderName = senderName;
            return this;
        }

        public Builder message(String message) {
            this.message = message;
            return this;
        }

        public Builder dryRun(boolean dryRun) {
            this.dryRun = dryRun;
            return this;
        }

        public Builder trigger(String signal, String label) {
            this.triggerSignal = signal;
            this.triggerLabel = label;
            return this;
        }

        public Builder layer(String key, String status, String detail) {
            return layer(key, status, detail, Map.of());
        }

        public Builder layer(String key, String status, String detail, Map<String, Object> meta) {
            layers.put(key, new Layer(key, STAGE_TITLES.getOrDefault(key, key), status, detail,
                    meta == null ? Map.of() : meta));
            return this;
        }

        public Builder outcome(String outcome, String outcomeLabel, String haltStage) {
            this.outcome = outcome;
            this.outcomeLabel = outcomeLabel;
            this.haltStage = haltStage;
            return this;
        }

        public Builder reply(String reply) {
            this.reply = reply;
            return this;
        }

        public Builder rawReply(String rawReply) {
            this.rawReply = rawReply;
            return this;
        }

        public Builder markers(ReplyMarkers markers) {
            this.markers = markers;
            return this;
        }

        public Builder latencyMs(Long latencyMs) {
            this.latencyMs = latencyMs;
            return this;
        }

        public Builder usage(Usage usage) {
            this.usage = usage;
            return this;
        }

        public Builder error(String error) {
            this.error = error;
            return this;
        }

        public BotDecisionTrace build() {
            List<Layer> ordered = new ArrayList<>(STAGE_ORDER.size());
            for (String key : STAGE_ORDER) {
                Layer layer = layers.get(key);
                if (layer == null) {
                    layer = new Layer(key, STAGE_TITLES.get(key), "skip", "未进入该层", Map.of());
                }
                ordered.add(layer);
            }
            return new BotDecisionTrace(
                    id != null ? id : UUID.randomUUID().toString().substring(0, 8),
                    time > 0 ? time : System.currentTimeMillis(),
                    messageLogId,
                    source,
                    groupId,
                    groupName,
                    senderId,
                    senderName,
                    message,
                    dryRun,
                    triggerSignal,
                    triggerLabel,
                    List.copyOf(ordered),
                    outcome,
                    outcomeLabel,
                    haltStage,
                    reply,
                    rawReply,
                    markers,
                    latencyMs,
                    usage,
                    error);
        }
    }
}
