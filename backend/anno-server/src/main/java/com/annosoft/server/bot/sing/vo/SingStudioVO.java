package com.annosoft.server.bot.sing.vo;

import java.util.List;

/**
 * 点唱台（独立管理页 + API）VO：服务状态/音色选项、歌曲搜索、生成请求与结果、历史作品
 */
public final class SingStudioVO {

    private SingStudioVO() {
    }

    /**
     * 页面初始化选项：模块开关、台式机配置/在线状态、可用音色与默认参数
     */
    public record Options(
            boolean enabled,
            boolean configured,
            boolean online,
            boolean busy,
            Integer freeVramMb,
            String gpu,
            List<String> voices,
            String voiceId,
            int clipDurationSeconds,
            int diffusionSteps,
            int dailyLimitPerGroup) {
    }

    /**
     * 网易云搜索候选歌曲
     */
    public record SongItem(long id, String title, String artist, long durationMs) {
    }

    public record SearchResult(String query, List<SongItem> songs) {
    }

    /**
     * 生成请求：songId 必填（来自搜索候选），其余可选（null 用服务端默认/自动选副歌）
     */
    public record GenerateRequest(
            Long songId,
            String title,
            String artist,
            Long durationMs,
            String voiceId,
            Double startSec,
            Integer durationSec,
            Integer diffusionSteps) {
    }

    /**
     * 生成结果 / 历史作品条目
     */
    public record CoverItem(
            String fileName,
            String url,
            String title,
            String artist,
            long songId,
            String voiceId,
            double startSec,
            int durationSec,
            int diffusionSteps,
            long sizeBytes,
            long elapsedMs,
            long createdAt) {
    }

    public record History(List<CoverItem> items) {
    }

    public record LoadedAudio(byte[] bytes, String mimeType) {
    }
}
