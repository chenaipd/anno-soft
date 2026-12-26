package com.annosoft.server.bot.groupchat.service;

import com.annosoft.server.bot.trace.BotDecisionTrace;

/**
 * 一次群聊 AI 决策的结果（被动回复 / 主动说话 / 沙箱共用）：
 * status 取值 reply（模型给出回复）/ silent（NO_REPLY 或空输出）/ error（AI 调用异常）
 */
public record BotDecisionOutcome(String status, String rawReply, String reply, long latencyMs,
                                 BotDecisionTrace.Usage usage, String error) {

    public static final String STATUS_REPLY = "reply";
    public static final String STATUS_SILENT = "silent";
    public static final String STATUS_ERROR = "error";

    public boolean isReply() {
        return STATUS_REPLY.equals(status);
    }

    public boolean isSilent() {
        return STATUS_SILENT.equals(status);
    }

    public boolean isError() {
        return STATUS_ERROR.equals(status);
    }
}
