package com.annosoft.server.bot.record.vo;

import java.util.List;

/**
 * Redis 自保配额水位与在线会话开关状态 VO（所有群号/用户 ID 均已脱敏）
 */
public record RedisGuardsVO(
        boolean redisAvailable,
        boolean onlineManageEnabled,
        String keyPrefix,
        int scannedKeys,
        Limits limits,
        List<GroupGuardItem> groups,
        List<PrivateRateItem> privateLimits) {

    public record Limits(
            int repliesPerMinute,
            int cooldownSeconds,
            int dailyQuota,
            int imagegenDailyLimit,
            int musicDailyLimit,
            int privateRateLimitPerMinute) {
    }

    public record GroupGuardItem(
            String groupIdMasked,
            long minuteCount,
            long minuteTtlSeconds,
            long cooldownTtlSeconds,
            long dailyQuotaUsed,
            long dailyQuotaTtlSeconds,
            long imagegenUsed,
            long musicUsed,
            long chatterWindowTtlSeconds,
            long proactiveCooldownTtlSeconds) {
    }

    public record PrivateRateItem(
            String userIdMasked,
            long minuteCount,
            long minuteTtlSeconds) {
    }
}
