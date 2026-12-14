package com.annosoft.server.bot.chat;

import com.annosoft.redis.config.AnnoRedisProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 每用户限流（Redis 固定窗口，替代 MVP 的进程内 Guava RateLimiter）：
 * 10 次/分钟，key = {@code anno:onebot:rl:<userId>}，60s 自动过期。
 * <p>
 * QQ 协议侧账号有风控，低频回复本身是自保；超限调用方静默丢弃不回复。
 * Redis 版重启后配额不重置，也为多实例部署铺路（每用户全局限流）。
 */
@Component
public class OneBotRateLimiter {

    /**
     * 窗口长度（秒）
     */
    private static final String WINDOW_SECONDS = "60";

    /**
     * 窗口内最大放行次数
     */
    private static final int LIMIT_PER_WINDOW = 10;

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

    public OneBotRateLimiter(StringRedisTemplate redis, AnnoRedisProperties redisProperties) {
        this.redis = redis;
        this.prefix = redisProperties.keyPrefix();
    }

    /**
     * @return true = 放行
     */
    public boolean tryAcquire(long userId) {
        Long count = redis.execute(INCR_SCRIPT, List.of(prefix + "onebot:rl:" + userId), WINDOW_SECONDS);
        return count != null && count <= LIMIT_PER_WINDOW;
    }
}
