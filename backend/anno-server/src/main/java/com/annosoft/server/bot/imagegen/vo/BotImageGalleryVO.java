package com.annosoft.server.bot.imagegen.vo;

import java.util.List;

/**
 * 生图画廊总览 + 单次预览生成结果
 */
public record BotImageGalleryVO(
        boolean enabled,
        boolean ready,
        String provider,
        String storeDir,
        int dailyLimitPerGroup,
        List<Item> items) {

    public record Item(
            String fileName,
            long sizeBytes,
            long createdAt,
            String prompt,
            String url) {
    }

    public record PreviewResult(
            String mode,
            String fileName,
            String dataUrl,
            String url,
            String prompt,
            String provider,
            long latencyMs) {
    }
}
