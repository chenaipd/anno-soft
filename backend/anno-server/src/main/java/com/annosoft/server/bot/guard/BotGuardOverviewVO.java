package com.annosoft.server.bot.guard;

import java.util.List;

/**
 * 自保雷达总览 VO：一个接口返回全部限流/配额/节流状态（只读快照，前端本地按 TTL 做秒级倒计时）。
 * 所有时间类字段为「抓取瞬间的剩余秒数」，前端用 generatedAt 与本地时钟推算递减。
 */
public record BotGuardOverviewVO(
        long generatedAt,
        boolean redisAvailable,
        String keyPrefix,
        int scannedKeys,
        long scanCostMs,
        Limits limits,
        List<GroupCard> groups,
        List<PrivateLimit> privates) {

    /**
     * 当前生效阈值（配置中心热值 + 机器人模块状态）
     */
    public record Limits(
            boolean groupEnabled,
            int repliesPerMinute,
            int cooldownSeconds,
            int dailyQuota,
            int contextWindowMinutes,
            boolean chatterEnabled,
            int chatterDecisionIntervalSeconds,
            int chatterMinHumanMessages,
            int chatterMinIntervalSeconds,
            double chatterProbability,
            boolean proactiveEnabled,
            int proactiveCheckSeconds,
            int proactiveMinIntervalMinutes,
            double proactiveProbability,
            String proactiveQuietHours,
            boolean imagegenEnabled,
            String imagegenProvider,
            int imagegenDailyLimit,
            boolean musicEnabled,
            int musicDailyLimit,
            boolean singEnabled,
            int singDailyLimit,
            boolean voiceEnabled,
            String voiceProvider,
            int privateRateLimitPerMinute,
            List<String> wakeWords) {
    }

    /**
     * 单群防护状态卡：已用计数 + 剩余 TTL（无 key 为 0）
     */
    public record GroupCard(
            long groupId,
            String groupName,
            String presetKey,
            boolean hasProfile,
            boolean dryRun,
            boolean voiceAll,
            long minuteUsed,
            long minuteTtlSeconds,
            long cooldownTtlSeconds,
            long dailyUsed,
            long dailyTtlSeconds,
            long imagegenUsed,
            long imagegenTtlSeconds,
            long musicUsed,
            long musicTtlSeconds,
            long singUsed,
            long singTtlSeconds,
            long chatterWindowTtlSeconds,
            long proactiveIntervalTtlSeconds) {
    }

    /**
     * 私聊分钟限流条目（用户 ID 脱敏）
     */
    public record PrivateLimit(String userIdMasked, long minuteUsed, long minuteTtlSeconds) {
    }
}
