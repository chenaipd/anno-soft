package com.annosoft.server.bot.persona.vo;

import java.time.LocalDateTime;

/**
 * 群成员档案（bot_group_member）：display_name/role/last_seen 事件自动刷新，persona/notes 人工维护
 */
public record GroupMemberVO(Long id, Long memberQq, String displayName, String role,
                            String persona, String notes, LocalDateTime lastSeen) {
}