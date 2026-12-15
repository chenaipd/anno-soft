package com.annosoft.server.bot.persona.vo;

/**
 * 群档案编辑请求（按群号 upsert；presetKey 空 = 用默认人格）
 */
public record GroupProfileSaveRequest(String groupName, String presetKey,
                                      String relations, String topics, String notes) {
}