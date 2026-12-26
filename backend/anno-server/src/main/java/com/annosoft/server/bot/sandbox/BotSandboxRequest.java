package com.annosoft.server.bot.sandbox;

/**
 * Bot 沙箱模拟请求：group 关联真实群档案/成员/上下文（可为空=虚拟群）；
 * presetKey / systemPromptOverride 可临时覆盖人格与系统提示词（不写库）；
 * context 非 null 时用自定义上下文替代真实群上下文
 */
public record BotSandboxRequest(
        Long groupId,
        String presetKey,
        String systemPromptOverride,
        String senderName,
        String message,
        Boolean simulateAt,
        String context) {
}
