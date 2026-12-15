package com.annosoft.server.bot.persona.vo;

/**
 * 人格预设新建/编辑请求（enabled 缺省视为启用）
 */
public record PresetSaveRequest(String presetKey, String name, String systemPrompt, Boolean enabled) {
}