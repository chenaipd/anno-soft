package com.annosoft.server.bot.persona.vo;

import java.time.LocalDateTime;

/**
 * 群档案（bot_group_profile）：关系/话题/备注自由文本，改库即时生效
 */
public record GroupProfileVO(Long groupId, String groupName, String presetKey,
                             String relations, String topics, String notes, LocalDateTime updateTime) {
}