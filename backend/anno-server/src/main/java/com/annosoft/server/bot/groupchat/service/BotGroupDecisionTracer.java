package com.annosoft.server.bot.groupchat.service;

import com.annosoft.onebot.event.OneBotEvent;
import com.annosoft.server.bot.groupchat.config.GroupChatSettings;
import com.annosoft.server.bot.trace.BotDecisionTrace;
import com.annosoft.server.bot.trace.BotDecisionTraceRecorder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.annosoft.server.bot.trace.BotDecisionTrace.STAGE_DELIVER;
import static com.annosoft.server.bot.trace.BotDecisionTrace.STAGE_GATE;
import static com.annosoft.server.bot.trace.BotDecisionTrace.STAGE_SENTINEL;
import static com.annosoft.server.bot.trace.BotDecisionTrace.STAGE_THROTTLE;
import static com.annosoft.server.bot.trace.BotDecisionTrace.STAGE_TRIGGER;

/**
 * 群聊漏斗的追踪装配器：把「哪一层放行/拦下、AI 哨兵结果、发送出口」翻译成
 * {@link BotDecisionTrace} 并交给记录器。放在 BotGroupChatService 外面，
 * 让编排服务只管流程，不背 trace 拼装细节。
 */
@Component
@ConditionalOnProperty(prefix = "anno.onebot", name = "enabled", havingValue = "true")
public class BotGroupDecisionTracer {

    private static final int MESSAGE_MAX = 600;

    private final BotDecisionTraceRecorder recorder;
    private final GroupChatSettings settings;

    public BotGroupDecisionTracer(BotDecisionTraceRecorder recorder, GroupChatSettings settings) {
        this.recorder = recorder;
        this.settings = settings;
    }

    public void disabled(OneBotEvent.GroupMessage event, String text, Long logId, boolean dryRun) {
        recorder.record(base(event, text, logId, dryRun)
                .trigger("NONE", "群聊回复总开关关闭")
                .layer(STAGE_TRIGGER, "block", "群聊回复总开关关闭，消息只落库 / 收表情 / 建成员档案")
                .outcome("disabled", "群聊关闭", STAGE_TRIGGER)
                .build());
    }

    public void ignored(OneBotEvent.GroupMessage event, String text, Long logId, boolean dryRun) {
        String detail = settings.current().chatter()
                ? "未命中 @ / 回复 bot / 唤醒词（闲聊参与开启，但消息无可读文本，不触发决策）"
                : "未命中 @ / 回复 bot / 唤醒词（闲聊参与关闭，普通消息只进上下文与落库）";
        recorder.record(base(event, text, logId, dryRun)
                .trigger("NONE", "未命中触发条件")
                .layer(STAGE_TRIGGER, "block", detail)
                .outcome("ignored", "未触发", STAGE_TRIGGER)
                .build());
    }

    public void gateBlocked(OneBotEvent.GroupMessage event, String text, Long logId, boolean dryRun,
                            BotGroupTrigger.Result trigger, BotGroupGate.GateResult gate) {
        recorder.record(base(event, text, logId, dryRun)
                .trigger(trigger.signal().name(), trigger.signal().description())
                .layer(STAGE_TRIGGER, "pass", triggerDetail(trigger), Map.of("signal", trigger.signal().name()))
                .layer(STAGE_GATE, "block", gate.detail(), gate.meta())
                .outcome("blocked", "自保闸门拦截", STAGE_GATE)
                .build());
    }

    public void throttleBlocked(OneBotEvent.GroupMessage event, String text, Long logId, boolean dryRun,
                                BotGroupTrigger.Result trigger, BotGroupGate.GateResult gate,
                                BotChatterThrottle.ThrottleResult throttle) {
        recorder.record(base(event, text, logId, dryRun)
                .trigger(trigger.signal().name(), trigger.signal().description())
                .layer(STAGE_TRIGGER, "pass", triggerDetail(trigger), Map.of("signal", trigger.signal().name()))
                .layer(STAGE_GATE, "pass", gate.detail(), gate.meta())
                .layer(STAGE_THROTTLE, "block", throttle.detail(), throttle.meta())
                .outcome("blocked", "闲聊节流拦截", STAGE_THROTTLE)
                .build());
    }

    /**
     * 进入 AI 决策后的终态（回复 / 沉默 / 出错 / 空回复）
     */
    public void finished(OneBotEvent.GroupMessage event, String text, Long logId, boolean dryRun,
                         String groupName, BotGroupTrigger.Result trigger, BotGroupGate.GateResult gate,
                         BotChatterThrottle.ThrottleResult throttle, BotDecisionOutcome decision,
                         BotDeliveryResult delivery) {
        BotDecisionTrace.Builder builder = base(event, text, logId, dryRun)
                .groupName(groupName)
                .trigger(trigger.signal().name(), trigger.signal().description())
                .layer(STAGE_TRIGGER, "pass", triggerDetail(trigger), Map.of("signal", trigger.signal().name()))
                .layer(STAGE_GATE, "pass", gate.detail(), gate.meta());
        if (throttle == null) {
            builder.layer(STAGE_THROTTLE, "skip", "未进入该层");
        } else if ("skip".equals(throttle.rule())) {
            builder.layer(STAGE_THROTTLE, "skip", throttle.detail());
        } else {
            builder.layer(STAGE_THROTTLE, "pass", throttle.detail(), throttle.meta());
        }
        applyDecision(builder, decision, delivery);
        recorder.record(builder.build());
    }

    /**
     * 主动说话决策 trace（定时唤醒 → AI 自决 → 发送出口）
     */
    public void proactive(long groupId, long selfId, boolean dryRun,
                          BotDecisionOutcome decision, BotDeliveryResult delivery) {
        BotDecisionTrace.Builder builder = BotDecisionTrace.builder()
                .source("proactive")
                .time(System.currentTimeMillis())
                .groupId(groupId)
                .senderId(selfId)
                .senderName("主动说话")
                .message("定时唤醒：群聊正在活跃，AI 自主决定是否插话")
                .dryRun(dryRun)
                .trigger("PROACTIVE", "定时唤醒：群窗口内有他人发言")
                .layer(STAGE_TRIGGER, "pass", "定时唤醒命中（静默时段外 + 群窗口内有他人发言 + 间隔/概率筛选通过）")
                .layer(STAGE_GATE, "pass", "冷却 / 分钟限流 / 日配额通过（定时检查时已校验）")
                .layer(STAGE_THROTTLE, "skip", "主动说话不走闲聊节流");
        applyDecision(builder, decision, delivery);
        recorder.record(builder.build());
    }

    private void applyDecision(BotDecisionTrace.Builder builder, BotDecisionOutcome decision,
                               BotDeliveryResult delivery) {
        Map<String, Object> meta = sentinelMeta(decision);
        builder.latencyMs(decision.latencyMs()).usage(decision.usage());
        if (decision.isError()) {
            String err = decision.error() == null || decision.error().isBlank() ? "未知错误" : decision.error();
            builder.layer(STAGE_SENTINEL, "error", "AI 调用失败：" + clip(err, 120), meta)
                    .error(err)
                    .outcome("error", "AI 调用失败", STAGE_SENTINEL);
            return;
        }
        if (decision.isSilent()) {
            String detail = decision.rawReply() == null
                    ? "模型返回空内容，视为沉默"
                    : "模型选择沉默（NO_REPLY：" + clip(decision.rawReply().replaceAll("\\s+", " "), 40) + "）";
            builder.layer(STAGE_SENTINEL, "silent", detail, meta)
                    .rawReply(decision.rawReply())
                    .outcome("silent", "哨兵沉默", STAGE_SENTINEL);
            return;
        }
        builder.layer(STAGE_SENTINEL, "reply",
                "模型决定回复（" + decision.latencyMs() + " ms" + tokensSuffix(decision.usage()) + "）", meta)
                .rawReply(decision.rawReply());
        if (delivery == null || delivery.isEmpty()) {
            builder.layer(STAGE_DELIVER, "empty", "剥离 [STICKER]/[VOICE]/[DRAW]/[MUSIC] 标记后无正文，未发送")
                    .markers(delivery == null ? null : delivery.markers())
                    .reply("")
                    .outcome("silent", "空回复沉默", STAGE_DELIVER);
            return;
        }
        boolean voice = delivery.markers() != null && delivery.markers().voice();
        builder.markers(delivery.markers()).reply(delivery.text());
        if (delivery.isSent()) {
            String companions = companionText(delivery.markers());
            String detail = (voice ? "语音已发送" : "文字已发送")
                    + (companions.isEmpty() ? "" : " · 附带 " + companions);
            builder.layer(STAGE_DELIVER, "sent", detail)
                    .outcome("replied", voice ? "语音回复" : "已回复", STAGE_DELIVER);
        } else if (delivery.isDryRun()) {
            builder.layer(STAGE_DELIVER, "dry_run", "调试群（dry-run）：回复只落库不真实发送")
                    .outcome("dry_run", "演练回复", STAGE_DELIVER);
        } else {
            builder.layer(STAGE_DELIVER, "failed", "协议端发送失败（未返回消息 id）")
                    .outcome("failed", "发送失败", STAGE_DELIVER);
        }
    }

    private BotDecisionTrace.Builder base(OneBotEvent.GroupMessage event, String text, Long logId, boolean dryRun) {
        return BotDecisionTrace.builder()
                .source("group")
                .time(System.currentTimeMillis())
                .groupId(event.groupId())
                .senderId(event.userId())
                .senderName(event.sender().displayName())
                .message(clip(text, MESSAGE_MAX))
                .messageLogId(logId)
                .dryRun(dryRun);
    }

    private static String triggerDetail(BotGroupTrigger.Result trigger) {
        return switch (trigger.signal()) {
            case AT -> "命中 @ 机器人";
            case REPLY -> "回复了 bot 的消息（messageId=" + trigger.repliedMessageId() + "）";
            case WAKE_WORD -> "命中唤醒词";
            case CHAT_JOIN -> "闲聊参与（chatter）：普通文本消息进入 AI 判断";
        };
    }

    private static Map<String, Object> sentinelMeta(BotDecisionOutcome decision) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("latencyMs", decision.latencyMs());
        BotDecisionTrace.Usage usage = decision.usage();
        if (usage != null) {
            if (usage.promptTokens() != null) {
                meta.put("promptTokens", usage.promptTokens());
            }
            if (usage.completionTokens() != null) {
                meta.put("completionTokens", usage.completionTokens());
            }
            if (usage.totalTokens() != null) {
                meta.put("totalTokens", usage.totalTokens());
            }
            if (usage.model() != null && !usage.model().isBlank()) {
                meta.put("model", usage.model());
            }
        }
        return meta;
    }

    private static String tokensSuffix(BotDecisionTrace.Usage usage) {
        if (usage == null || usage.totalTokens() == null) {
            return "";
        }
        return " · " + usage.totalTokens() + " tokens";
    }

    private static String companionText(BotDecisionTrace.ReplyMarkers markers) {
        if (markers == null) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        if (markers.sticker()) {
            parts.add("表情");
        }
        if (markers.drawPrompt() != null && !markers.drawPrompt().isBlank()) {
            parts.add("画图");
        }
        if (markers.musicQuery() != null && !markers.musicQuery().isBlank()) {
            parts.add("音乐卡片");
        }
        if (markers.singQuery() != null && !markers.singQuery().isBlank()) {
            parts.add("点唱");
        }
        return String.join(" / ", parts);
    }

    private static String clip(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }
}
