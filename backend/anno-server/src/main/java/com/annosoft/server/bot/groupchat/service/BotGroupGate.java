package com.annosoft.server.bot.groupchat.service;

import com.annosoft.redis.config.AnnoRedisProperties;
import com.annosoft.server.bot.groupchat.config.GroupChatSettings;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 群聊自保闸门（三层漏斗第三层）：冷却 → 分钟限流 → 日配额，三道全过才进 AI 决策。
 * <p>
 * 配额计数发生在真实发言成功后（{@link #recordReply}）而非放行时——NO_REPLY 决策
 * 不消耗任何配额，避免热闹但不需要 bot 插话的群把它「决策到静音」；
 * QQ 协议侧账号有风控，发言频率本身也是自保。
 */
@Slf4j
@Component
public class BotGroupGate {

    /**
     * INCR 与首次 EXPIRE 必须 Lua 原子执行：分开写时进程在两步间崩溃会留下永不过期的计数 key
     */
    private static final DefaultRedisScript<Long> INCR_SCRIPT = new DefaultRedisScript<>("""
            local count = redis.call('incr', KEYS[1])
            if count == 1 then
                redis.call('expire', KEYS[1], ARGV[1])
            end
            return count
            """, Long.class);

    private final StringRedisTemplate redis;
    private final String prefix;
    private final GroupChatSettings settings;

    public BotGroupGate(StringRedisTemplate redis, AnnoRedisProperties redisProperties, GroupChatSettings settings) {
        this.redis = redis;
        this.prefix = redisProperties.keyPrefix();
        this.settings = settings;
    }

    /**
     * 放行检查结果：rule 为 blocked 时的规则（cooldown / rate_limit / daily_quota）或 pass
     */
    public record GateResult(boolean passed, String rule, String detail, long minuteCount, long cooldownTtlSeconds,
                             long dailyCount, int repliesPerMinute, int cooldownSeconds, int dailyQuota) {

        public Map<String, Object> meta() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("rule", rule);
            map.put("minuteCount", minuteCount);
            map.put("repliesPerMinute", repliesPerMinute);
            map.put("dailyCount", dailyCount);
            map.put("dailyQuota", dailyQuota);
            map.put("cooldownSeconds", cooldownSeconds);
            map.put("cooldownTtlSeconds", cooldownTtlSeconds);
            return map;
        }
    }

    /**
     * 放行检查（只读，不消耗配额）：冷却中 / 分钟窗口满 / 日配额用尽均拦下。
     * 拦截原因在本类打 info 日志（观测用），调用方无需重复记录
     */
    public GateResult evaluate(long groupId) {
        var props = settings.current();
        int rpm = props.repliesPerMinute();
        int cooldown = props.cooldownSeconds();
        int quota = props.dailyQuota();
        String cooldownKey = cooldownKey(groupId);
        if (Boolean.TRUE.equals(redis.hasKey(cooldownKey))) {
            long ttl = ttlSeconds(cooldownKey, cooldown);
            log.info("群聊拦截(冷却中 {}s): groupId={}", cooldown, groupId);
            return new GateResult(false, "cooldown", "冷却中（剩余 " + ttl + "s）",
                    currentCount(rateKey(groupId)), ttl, currentCount(quotaKey(groupId)), rpm, cooldown, quota);
        }
        String minuteCount = redis.opsForValue().get(rateKey(groupId));
        long minute = parseLong(minuteCount);
        if (minuteCount != null && minute >= rpm) {
            log.info("群聊拦截(分钟限流 {}/{}): groupId={}", minuteCount, rpm, groupId);
            return new GateResult(false, "rate_limit", "分钟限流已满（" + minute + "/" + rpm + "）",
                    minute, 0, currentCount(quotaKey(groupId)), rpm, cooldown, quota);
        }
        String dailyCount = redis.opsForValue().get(quotaKey(groupId));
        long daily = parseLong(dailyCount);
        if (dailyCount != null && daily >= quota) {
            log.info("群聊拦截(日配额用尽 {}/{}): groupId={}", dailyCount, quota, groupId);
            return new GateResult(false, "daily_quota", "日配额用尽（" + daily + "/" + quota + "）",
                    minute, 0, daily, rpm, cooldown, quota);
        }
        return new GateResult(true, "pass",
                "冷却 / 分钟限流 / 日配额均通过（分钟 " + minute + "/" + rpm + " · 今日 " + daily + "/" + quota + "）",
                minute, 0, daily, rpm, cooldown, quota);
    }

    /**
     * 真实发言成功后记账：分钟计数 + 日配额 + 进入冷却
     */
    public void recordReply(long groupId) {
        redis.execute(INCR_SCRIPT, List.of(rateKey(groupId)), "60");
        redis.execute(INCR_SCRIPT, List.of(quotaKey(groupId)), "86400");
        redis.opsForValue().set(cooldownKey(groupId), "1", Duration.ofSeconds(settings.current().cooldownSeconds()));
    }

    private long ttlSeconds(String key, long fallback) {
        Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
        return ttl == null || ttl < 0 ? fallback : ttl;
    }

    private long currentCount(String key) {
        return parseLong(redis.opsForValue().get(key));
    }

    private static long parseLong(String value) {
        if (value == null || value.isBlank()) {
            return 0L;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private String rateKey(long groupId) {
        return prefix + "onebot:grp-rl:" + groupId;
    }

    /**
     * 日配额按天滚动：key 带日期后缀，跨天自然归零
     */
    private String quotaKey(long groupId) {
        return prefix + "onebot:grp-quota:" + groupId + ":" + java.time.LocalDate.now();
    }

    private String cooldownKey(long groupId) {
        return prefix + "onebot:grp-cd:" + groupId;
    }
}
