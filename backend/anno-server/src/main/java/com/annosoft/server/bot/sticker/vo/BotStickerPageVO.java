package com.annosoft.server.bot.sticker.vo;

import java.util.List;

/**
 * 表情库分页返回（前端表情包管理页）
 */
public record BotStickerPageVO(long total, List<Item> items) {

    /**
     * 单张表情：url 为协议端多媒体直链（rkey 有有效期，仅作补拉来源）；
     * 展示统一走本地代理地址 imageUrl，hasLocal 表示本地磁盘是否已有持久字节
     */
    public record Item(long id, String fileKey, String summary, String url,
                       String sourceChat, Integer hitCount, String lastSeen,
                       boolean hasLocal, String imageUrl) {
    }
}
