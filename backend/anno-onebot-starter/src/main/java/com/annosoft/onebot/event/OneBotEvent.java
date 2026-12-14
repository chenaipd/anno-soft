package com.annosoft.onebot.event;

/**
 * OneBot 11 事件模型（sealed：事件种类封闭，switch 的穷尽检查由编译器保证——
 * 未来 OneBot 12 / 官方 QQ 机器人平台迁移时，加 record + 补 case 即可，漏写直接编译失败）。
 * <p>
 * HTTP 上报的 post_type 有四类：message（消息）/ notice（通知）/ request（请求）/
 * meta_event（心跳、生命周期）。MVP 只结构化解析 message（私聊/群聊），
 * 其余统一落 {@link Other} 保留原始 JSON，需要时再拆成独立 record。
 */
public sealed interface OneBotEvent {

    /**
     * 消息发送者（缺省值用空串而非 null：避免空安全噪音）
     *
     * @param card 群名片（仅群消息有值，私聊为空串）
     * @param role 群身份 owner/admin/member（仅群消息有值，私聊为空串）
     */
    record Sender(long userId, String nickname, String card, String role) {

        /** 群消息显示名：群名片优先，无值回退昵称 */
        public String displayName() {
            return card.isBlank() ? nickname : card;
        }
    }

    /**
     * 私聊消息
     */
    record PrivateMessage(long time, long selfId, long userId, long messageId,
                          String rawMessage, Sender sender) implements OneBotEvent {
    }

    /**
     * 群聊消息
     */
    record GroupMessage(long time, long selfId, long userId, long groupId, long messageId,
                        String rawMessage, Sender sender) implements OneBotEvent {
    }

    /**
     * 兜底：notice/request/meta_event 及解析失败的事件，rawJson 保留原始报文便于排查与后续扩展
     */
    record Other(String postType, String rawJson) implements OneBotEvent {
    }
}
