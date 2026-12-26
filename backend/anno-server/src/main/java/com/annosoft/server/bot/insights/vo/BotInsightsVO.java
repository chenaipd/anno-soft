package com.annosoft.server.bot.insights.vo;

import java.util.List;

/**
 * 群聊洞察总览：按群/时间范围的活跃度、时段热力、活跃成员、内容类型与近期决策统计
 */
public record BotInsightsVO(
        long generatedAt,
        Long groupId,
        int days,
        Summary summary,
        List<DailyPoint> dailyTrend,
        List<HeatmapCell> heatmap,
        List<RankItem> topSenders,
        List<ContentSlice> contentTypes,
        DecisionStats decisions,
        List<GroupOption> groups) {

    public record Summary(
            long total,
            long inbound,
            long outbound,
            long activeDays,
            int busiestHour,
            long busiestHourCount,
            String topSender,
            long topSenderCount,
            String firstTime,
            String lastTime) {
    }

    public record DailyPoint(String day, long inbound, long outbound) {
    }

    /**
     * weekday: 0=周一 ... 6=周日；hour: 0-23
     */
    public record HeatmapCell(int weekday, int hour, long count) {
    }

    public record RankItem(String name, long count) {
    }

    public record ContentSlice(String type, long count) {
    }

    public record DecisionStats(
            long total,
            long replied,
            long dryRun,
            long silent,
            long blocked,
            long ignored,
            long error,
            long avgLatencyMs,
            long totalTokens) {
    }

    public record GroupOption(long groupId, String groupName, long messageCount) {
    }
}
