package com.annosoft.server.bot.record.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * QQ 机器人消息日志（bot_message_log）：收/发全量记录，供追溯与后续统计。
 * 建表 DDL 见 CLAUDE.md「QQ 机器人」章节（DDL 由使用方在 MySQL 中自行执行）。
 */
@Data
@TableName("bot_message_log")
public class BotMessageLogEntity {

    /**
     * 自增主键
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 会话类型：private / group
     */
    private String sessionType;

    /**
     * 会话 ID：私聊 = 对方 userId，群聊 = groupId
     */
    private Long chatId;

    /**
     * 发送者 QQ 号
     */
    private Long senderId;

    /**
     * 发送者昵称（群消息优先群名片 card）
     */
    private String senderNickname;

    /**
     * 方向：in = 收到 / out = 发出
     */
    private String direction;

    /**
     * 状态：ok / limited（限流丢弃）/ failed（AI 失败的兜底回复）/ dry_run（调试群未真实发送）
     */
    private String status;

    /**
     * 消息文本（QQ 非文本段为 CQ 码原样文本）
     */
    private String content;

    /**
     * 媒体直链 JSON 数组 [{"type":"image|record|video","url":"..."}]，来自 CQ 码 url 参数；无媒体为 null。URL 有时效
     */
    private String mediaUrls;

    /**
     * 图像理解一句话描述（anno.vision 转述完成后异步回填）：按 content 里的图片 fileKey 匹配本行，
     * 多图消息只填首张、已有值不覆盖（防重启重转述重复）；查库追溯图片含义用
     */
    private String imageDesc;

    /**
     * OneBot 消息 ID（发出的私聊消息为 0；群聊回复为发送后返回的真实 id）
     */
    private Long messageId;

    /**
     * 消息发送时间（OneBot 事件 time 字段，Unix 秒转本地时区）；发出的消息 = 发送时刻
     */
    private LocalDateTime messageTime;

    /**
     * 本条记录落库时间
     */
    private LocalDateTime createTime;
}
