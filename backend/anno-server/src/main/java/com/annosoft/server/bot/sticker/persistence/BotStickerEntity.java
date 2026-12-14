package com.annosoft.server.bot.sticker.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 表情库（bot_sticker）：从消息事件自动收集全量 image CQ 码（普通图片也入库，前端管理页
 * 删除策展），file_key 去重；url 为 NapCat 多媒体直链，
 * 带 rkey 有效期，靠「每次出现即刷新 last_seen/url」与发送成功回写保鲜，
 * 过期直链发送失败仅丢表情不影响文字回复。
 */
@Data
@TableName("bot_sticker")
public class BotStickerEntity {

    /** 自增主键 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 去重键（CQ 码 file 参数的 hash 文件名） */
    private String fileKey;

    /** 图片描述：CQ summary 原值（动画表情固定「动画表情」、商城表情为表情名）；库只收动画表情 */
    private String summary;

    /** 最近一次出现的下载直链（rkey 有有效期） */
    private String url;

    /** 最近来源（group:<群号> / private:<QQ>），观察用 */
    private String sourceChat;

    /** 累计出现次数（加权随机选取：常用表情更常被选，像真人习惯） */
    private Integer hitCount;

    /** 最近出现时间（新鲜度窗口判断用） */
    private LocalDateTime lastSeen;

    /** 收录时间 */
    private LocalDateTime createTime;
}
