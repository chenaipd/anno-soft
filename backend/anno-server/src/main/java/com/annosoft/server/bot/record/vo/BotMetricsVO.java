package com.annosoft.server.bot.record.vo;

import java.util.List;

/**
 * 机器人运营总览聚合报表 VO（纯只读统计）
 */
public record BotMetricsVO(
        Summary summary,
        List<DailyTrendPoint> dailyTrend,
        List<HourlyPoint> hourlyDistribution,
        List<StatusSlice> statusBreakdown,
        List<SessionSlice> sessionBreakdown) {

    public record Summary(
            long totalMessages,
            long inboundOk,
            long outboundOk,
            long outboundFailed,
            long limitedCount,
            long dryRunCount,
            double failureRate,
            long visionDescribedCount,
            long groupMessages,
            long privateMessages,
            long knowledgeDocCount,
            long knowledgeChunkCount,
            long presetCount,
            boolean ragStoreReady,
            String embeddingModel) {
    }

    public record DailyTrendPoint(
            String day,
            long inbound,
            long outboundOk,
            long outboundFailed) {
    }

    public record HourlyPoint(
            int hour,
            long count) {
    }

    public record StatusSlice(
            String status,
            String direction,
            long count) {
    }

    public record SessionSlice(
            String sessionType,
            long count) {
    }
}
