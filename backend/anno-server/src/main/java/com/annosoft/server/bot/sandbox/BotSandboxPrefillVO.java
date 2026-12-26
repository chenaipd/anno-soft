package com.annosoft.server.bot.sandbox;

import java.util.List;

/**
 * 沙箱预填数据：选中群档案后带出真实上下文快照、生效人格、成员数与当前漏斗配置（只读）
 */
public record BotSandboxPrefillVO(
        long groupId,
        String groupName,
        String effectivePresetKey,
        String profilePresetKey,
        String snapshot,
        int memberCount,
        boolean groupEnabled,
        boolean chatter,
        boolean dryRun,
        boolean voiceAll,
        List<String> wakeWords,
        long selfId) {
}
