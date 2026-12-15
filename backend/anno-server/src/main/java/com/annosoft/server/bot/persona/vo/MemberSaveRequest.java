package com.annosoft.server.bot.persona.vo;

/**
 * 成员档案人工字段编辑请求（只改 persona/notes，自动刷新字段不触碰）
 */
public record MemberSaveRequest(String persona, String notes) {
}