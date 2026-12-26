package com.annosoft.server.bot.live;

/**
 * 实时监看左侧群列表项：最近活跃群（取 bot_message_log 聚合）+ 群档案名/人格
 */
public record BotLiveGroupVO(
        long groupId,
        String groupName,
        String presetKey,
        long lastTime,
        long messageCount,
        String lastPreview,
        String lastDirection,
        String lastStatus) {
}
