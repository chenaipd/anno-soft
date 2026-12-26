package com.annosoft.server.bot.groupchat.service;

import com.annosoft.server.bot.trace.BotDecisionTrace;

/**
 * 发送出口结果：kind 取值 sent（已真实发送）/ dry_run（调试群只落库）/ failed（协议端发送失败）/
 * empty（剥离 [STICKER]/[VOICE]/[DRAW]/[MUSIC]/[SING] 标记后无正文，按沉默处理）
 */
public record BotDeliveryResult(String kind, String text, BotDecisionTrace.ReplyMarkers markers, Long messageId) {

    public static final String KIND_SENT = "sent";
    public static final String KIND_DRY_RUN = "dry_run";
    public static final String KIND_FAILED = "failed";
    public static final String KIND_EMPTY = "empty";

    public boolean isSent() {
        return KIND_SENT.equals(kind);
    }

    public boolean isDryRun() {
        return KIND_DRY_RUN.equals(kind);
    }

    public boolean isFailed() {
        return KIND_FAILED.equals(kind);
    }

    public boolean isEmpty() {
        return KIND_EMPTY.equals(kind);
    }
}
