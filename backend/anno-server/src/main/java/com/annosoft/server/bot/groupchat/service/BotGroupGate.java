package com.annosoft.server.bot.groupchat.service;

import com.annosoft.redis.config.AnnoRedisProperties;
import com.annosoft.server.bot.groupchat.config.GroupChatSettings;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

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
     * 放行检查（只读，不消耗配额）：冷却中 / 分钟窗口满 / 日配额用尽均拦下。
     * 拦截原因在本类打 info 日志（观测用），调用方无需重复记录
     */
    public boolean tryPass(long groupId) {
        if (Boolean.TRUE.equals(redis.hasKey(cooldownKey(groupId)))) {
            log.info("群聊拦截(冷却中 {}s): groupId={}", settings.current().cooldownSeconds(), groupId);
            return false;
        }
        String minuteCount = redis.opsForValue().get(rateKey(groupId));
        if (minuteCount != null && Long.parseLong(minuteCount) >= settings.current().repliesPerMinute()) {
            log.info("群聊拦截(分钟限流 {}/{}): groupId={}", minuteCount, settings.current().repliesPerMinute(), groupId);
            return false;
        }
        String dailyCount = redis.opsForValue().get(quotaKey(groupId));
        if (dailyCount != null && Long.parseLong(dailyCount) >= settings.current().dailyQuota()) {
            log.info("群聊拦截(日配额用尽 {}/{}): groupId={}", dailyCount, settings.current().dailyQuota(), groupId);
            return false;
        }
        return true;
    }

    /**
     * 真实发言成功后记账：分钟计数 + 日配额 + 进入冷却
     */
    public void recordReply(long groupId) {
        redis.execute(INCR_SCRIPT, List.of(rateKey(groupId)), "60");
        redis.execute(INCR_SCRIPT, List.of(quotaKey(groupId)), "86400");
        redis.opsForValue().set(cooldownKey(groupId), "1", Duration.ofSeconds(settings.current().cooldownSeconds()));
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
