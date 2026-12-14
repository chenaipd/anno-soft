package com.annosoft.server.bot.persona.persistence;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 群成员档案 Mapper：通用 CRUD 来自 BaseMapper（读为主）；
 * 唯一的自写语句是事件驱动的 upsert（MyBatis-Plus 无原生 upsert 支持）
 */
@Mapper
public interface BotGroupMemberMapper extends BaseMapper<BotGroupMemberEntity> {

    /**
     * 事件自动建档：新成员插入、老成员刷新名片/身份/最近发言；persona/notes 不触碰。
     * 用 alias 新语法（VALUES() 自 MySQL 8.0.20 起弃用），要求 MySQL 8.0.19+
     */
    @Insert("""
            INSERT INTO bot_group_member (group_id, member_qq, display_name, role, last_seen)
            VALUES (#{groupId}, #{memberQq}, #{displayName}, #{role}, NOW()) AS new
            ON DUPLICATE KEY UPDATE
                display_name = new.display_name,
                role = new.role,
                last_seen = new.last_seen
            """)
    void upsertFromEvent(@Param("groupId") long groupId, @Param("memberQq") long memberQq,
                         @Param("displayName") String displayName, @Param("role") String role);
}
