package com.annosoft.server.bot.persona.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 群成员档案（bot_group_member）：一人一群一条，由群消息事件自动建档与刷新
 * （display_name/role/last_seen 随每条群消息 upsert），persona/notes 为人工维护字段
 * 自动刷新不触碰——「谁在群里」机器维护，「认识一个人」人工补充。
 */
@Data
@TableName("bot_group_member")
public class BotGroupMemberEntity {

    /** 自增主键 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 群号 */
    private Long groupId;

    /** 成员 QQ 号 */
    private Long memberQq;

    /** 显示名（群名片优先回退昵称，事件自动刷新） */
    private String displayName;

    /** 群身份：群主 / 管理员（事件自动刷新，普通成员为空） */
    private String role;

    /** 性格、说话风格、关注点（人工维护，AI 认识此人的核心字段） */
    private String persona;

    /** 其他备注：忌讳、背景、与 bot 的特殊约定（人工维护） */
    private String notes;

    /** 最近一次发言时间（事件自动刷新） */
    private LocalDateTime lastSeen;

    /** 更新时间 */
    private LocalDateTime updateTime;
}
