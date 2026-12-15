package com.annosoft.server.bot.persona.vo;

import java.time.LocalDateTime;

/**
 * AI 人格预设（bot_ai_preset）：改库即时生效，前端人格管理页用
 */
public record PresetVO(Long id, String presetKey, String name, String systemPrompt,
                       boolean enabled, LocalDateTime updateTime) {
}