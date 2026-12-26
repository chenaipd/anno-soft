package com.annosoft.server.bot.sandbox;

import com.annosoft.server.bot.trace.BotDecisionTrace;

import java.util.List;

/**
 * 沙箱模拟结果：触发判定 → AI 决策 → 回复标记解析 + 实际下发的提示词（用于提示词调试）。
 * 全程不发送真实消息、不写上下文/落库、不消耗配额/冷却。
 */
public record BotSandboxResultVO(
        long time,
        long totalLatencyMs,
        boolean triggered,
        String triggerSignal,
        String triggerLabel,
        String triggerDetail,
        String outcome,
        String outcomeLabel,
        String rawReply,
        String reply,
        BotDecisionTrace.ReplyMarkers markers,
        long latencyMs,
        BotDecisionTrace.Usage usage,
        String error,
        String personaPresetKey,
        String systemPrompt,
        String userPrompt) {

    static BotSandboxResultVO ignored(long time, long totalLatencyMs, String triggerDetail, String presetKey) {
        return new BotSandboxResultVO(time, totalLatencyMs, false, "NONE", "未命中触发条件", triggerDetail,
                "ignored", "未触发", null, null, null, 0, null, null, presetKey, null, null);
    }
}
