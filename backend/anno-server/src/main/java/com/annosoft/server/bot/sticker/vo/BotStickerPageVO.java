package com.annosoft.server.bot.sticker.vo;

import java.util.List;

/**
 * 表情库分页返回（前端表情包管理页）
 */
public record BotStickerPageVO(long total, List<Item> items) {

    /**
     * 单张表情：url 为 NapCat 多媒体直链（rkey 有有效期，过期前端加载会裂图，属正常现象）
     */
    public record Item(long id, String fileKey, String summary, String url,
                       String sourceChat, Integer hitCount, String lastSeen) {
    }
}
