package com.annosoft.server.bot.persona.service;

import com.annosoft.onebot.event.OneBotEvent;
import com.annosoft.server.bot.persona.persistence.BotGroupMemberMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 群成员自动建档（群消息事件驱动）：每条群消息 upsert 一次 bot_group_member，
 * 名片/群身份/最近发言自动保鲜，新成员发言即建档——不需要人工录入「谁在群里」。
 * persona/notes 等认知字段人工补充（见 Mapper upsert，自动刷新不触碰）。
 * <p>
 * 写放大可控：小群消息频率低，本地 MySQL 单行 upsert 亚毫秒；建档异常只记日志，
 * 不阻断消息落库与回复主链路。
 */
@Slf4j
@Component
public class BotGroupMemberSync {

    private final BotGroupMemberMapper mapper;

    public BotGroupMemberSync(BotGroupMemberMapper mapper) {
        this.mapper = mapper;
    }

    public void sync(OneBotEvent.GroupMessage event) {
        OneBotEvent.Sender sender = event.sender();
        if (sender.userId() <= 0) {
            return; // 匿名/异常事件无有效 QQ 号，不建档
        }
        try {
            mapper.upsertFromEvent(event.groupId(), sender.userId(), sender.displayName(), roleCn(sender.role()));
        } catch (Exception e) {
            log.error("群成员自动建档失败: groupId={}, memberQq={}", event.groupId(), sender.userId(), e);
        }
    }

    /**
     * 协议端 role 枚举（owner/admin/member）→ 中文（存中文便于人工读表与直接拼进 prompt）；普通成员留空
     */
    private static String roleCn(String role) {
        return switch (role) {
            case "owner" -> "群主";
            case "admin" -> "管理员";
            default -> "";
        };
    }
}
