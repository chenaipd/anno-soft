package com.annosoft.server.bot.trace;

import com.annosoft.redis.config.AnnoRedisProperties;
import com.annosoft.server.bot.live.BotLiveHub;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * 决策追踪记录器：内存环形缓冲（兜底）+ Redis 列表（重启后仍可回看最近 {@value #CAPACITY} 条，
 * TTL 7 天）+ SSE 实时推送。任何存储/推送失败只降级不抛异常——追踪是观测设施，
 * 不能因为它影响消息主链路。
 */
@Slf4j
@Component
public class BotDecisionTraceRecorder {

    private static final int CAPACITY = 300;
    private static final String REDIS_KEY_SUFFIX = "onebot:decisions";
    private static final Duration REDIS_TTL = Duration.ofDays(7);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Deque<BotDecisionTrace> ring = new ArrayDeque<>();
    private final Object lock = new Object();
    private final BotLiveHub liveHub;
    private final ObjectProvider<StringRedisTemplate> redisProvider;
    private final ObjectProvider<AnnoRedisProperties> redisPropsProvider;

    public BotDecisionTraceRecorder(BotLiveHub liveHub,
                                    ObjectProvider<StringRedisTemplate> redisProvider,
                                    ObjectProvider<AnnoRedisProperties> redisPropsProvider) {
        this.liveHub = liveHub;
        this.redisProvider = redisProvider;
        this.redisPropsProvider = redisPropsProvider;
    }

    public void record(BotDecisionTrace trace) {
        if (trace == null) {
            return;
        }
        synchronized (lock) {
            ring.addFirst(trace);
            while (ring.size() > CAPACITY) {
                ring.removeLast();
            }
        }
        persist(trace);
        liveHub.publishDecision(trace);
    }

    /**
     * 最近决策，按时间倒序（最新在前）。groupId / outcome / source 为空或非正数时不过滤
     */
    public List<BotDecisionTrace> recent(int limit, Long groupId, String outcome, String source) {
        int safeLimit = Math.clamp(limit, 1, CAPACITY);
        return loadRecent().stream()
                .filter(t -> groupId == null || groupId <= 0 || t.groupId() == groupId)
                .filter(t -> outcome == null || outcome.isBlank() || outcome.equals(t.outcome()))
                .filter(t -> source == null || source.isBlank() || source.equals(t.source()))
                .limit(safeLimit)
                .toList();
    }

    private List<BotDecisionTrace> loadRecent() {
        StringRedisTemplate redis = redisProvider.getIfAvailable();
        if (redis != null) {
            try {
                List<String> rows = redis.opsForList().range(redisKey(), 0, CAPACITY - 1);
                if (rows != null && !rows.isEmpty()) {
                    List<BotDecisionTrace> parsed = new ArrayList<>(rows.size());
                    for (String row : rows) {
                        try {
                            parsed.add(JSON.readValue(row, BotDecisionTrace.class));
                        } catch (Exception ignored) {
                            // 单条损坏不影响其余记录
                        }
                    }
                    if (!parsed.isEmpty()) {
                        return parsed;
                    }
                }
            } catch (Exception e) {
                log.debug("读取决策追踪 Redis 失败，回退内存缓冲: {}", e.getMessage());
            }
        }
        synchronized (lock) {
            return new ArrayList<>(ring);
        }
    }

    private void persist(BotDecisionTrace trace) {
        StringRedisTemplate redis = redisProvider.getIfAvailable();
        if (redis == null) {
            return;
        }
        try {
            String key = redisKey();
            redis.opsForList().leftPush(key, JSON.writeValueAsString(trace));
            redis.opsForList().trim(key, 0, CAPACITY - 1);
            redis.expire(key, REDIS_TTL);
        } catch (Exception e) {
            log.debug("决策追踪写入 Redis 失败（忽略，仅保留内存）: {}", e.getMessage());
        }
    }

    private String redisKey() {
        AnnoRedisProperties props = redisPropsProvider.getIfAvailable();
        String prefix = props != null && props.keyPrefix() != null ? props.keyPrefix() : "";
        return prefix + REDIS_KEY_SUFFIX;
    }
}
