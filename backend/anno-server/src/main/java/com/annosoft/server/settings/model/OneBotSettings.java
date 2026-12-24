package com.annosoft.server.settings.model;

import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * OneBot 连接域绑定形状（前缀 anno.onebot）：starter 的 OneBotProperties 之外
 * 多收一个 chat-preset-key（@Value 注入 BotAiPresetLoader，启动期绑定），
 * 故不直接复用 starter record 而在此定义管理侧形状。全部重启生效。
 */
public record OneBotSettings(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("") String reportToken,
        @DefaultValue("") String apiToken,
        @DefaultValue("http://127.0.0.1:3000") String apiBaseUrl,
        @DefaultValue("json-empty") String reportReply,
        @DefaultValue("qq_bot") String chatPresetKey) {
}