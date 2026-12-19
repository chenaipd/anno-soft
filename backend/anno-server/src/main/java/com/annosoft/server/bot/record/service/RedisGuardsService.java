package com.annosoft.server.bot.record.service;

import com.annosoft.auth.session.TokenSessionService;
import com.annosoft.redis.config.AnnoRedisProperties;
import com.annosoft.server.bot.groupchat.config.GroupChatProperties;
import com.annosoft.server.bot.groupchat.config.GroupChatSettings;
import com.annosoft.server.bot.imagegen.config.BotImageGenProperties;
import com.annosoft.server.bot.music.config.BotMusicProperties;
import com.annosoft.server.bot.record.vo.BotMessageLogVO;
import com.annosoft.server.bot.record.vo.RedisGuardsVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Redis 自保配额水位只读巡检服务：严格使用非阻塞 SCAN（单模式上限 200 个 key），禁止使用 KEYS。
 */
@Slf4j
@Service
public class RedisGuardsService {

    private static final int MAX_SCAN_KEYS = 200;
    private static final int SCAN_COUNT_HINT = 100;
    private static final int PRIVATE_LIMIT_PER_MINUTE = 10;

    private final ObjectProvider<StringRedisTemplate> redisProvider;
    private final ObjectProvider<AnnoRedisProperties> redisPropsProvider;
    private final ObjectProvider<GroupChatSettings> groupChatSettingsProvider;
    private final ObjectProvider<BotImageGenProperties> imageGenPropsProvider;
    private final ObjectProvider<BotMusicProperties> musicPropsProvider;
    private final ObjectProvider<TokenSessionService> sessionServiceProvider;

    public RedisGuardsService(ObjectProvider<StringRedisTemplate> redisProvider,
                              ObjectProvider<AnnoRedisProperties> redisPropsProvider,
                              ObjectProvider<GroupChatSettings> groupChatSettingsProvider,
                              ObjectProvider<BotImageGenProperties> imageGenPropsProvider,
                              ObjectProvider<BotMusicProperties> musicPropsProvider,
                              ObjectProvider<TokenSessionService> sessionServiceProvider) {
        this.redisProvider = redisProvider;
        this.redisPropsProvider = redisPropsProvider;
        this.groupChatSettingsProvider = groupChatSettingsProvider;
        this.imageGenPropsProvider = imageGenPropsProvider;
        this.musicPropsProvider = musicPropsProvider;
        this.sessionServiceProvider = sessionServiceProvider;
    }

    public RedisGuardsVO inspect() {
        boolean onlineManageEnabled = sessionServiceProvider.getIfAvailable() != null;
        AnnoRedisProperties redisProps = redisPropsProvider.getIfAvailable();
        String prefix = redisProps != null && redisProps.keyPrefix() != null ? redisProps.keyPrefix() : "";

        GroupChatSettings groupSettings = groupChatSettingsProvider.getIfAvailable();
        GroupChatProperties groupProps = groupSettings != null ? groupSettings.current() : null;
        BotImageGenProperties imgProps = imageGenPropsProvider.getIfAvailable();
        BotMusicProperties musicProps = musicPropsProvider.getIfAvailable();

        RedisGuardsVO.Limits limits = new RedisGuardsVO.Limits(
                groupProps != null ? groupProps.repliesPerMinute() : 4,
                groupProps != null ? groupProps.cooldownSeconds() : 60,
                groupProps != null ? groupProps.dailyQuota() : 200,
                imgProps != null ? imgProps.dailyLimitPerGroup() : 10,
                musicProps != null ? musicProps.dailyLimitPerGroup() : 10,
                PRIVATE_LIMIT_PER_MINUTE
        );

        StringRedisTemplate redis = redisProvider.getIfAvailable();
        if (redis == null) {
            return new RedisGuardsVO(false, onlineManageEnabled, prefix, 0, limits, List.of(), List.of());
        }

        String today = LocalDate.now().toString();
        String groupBase = prefix + "onebot:grp-";
        String privateBase = prefix + "onebot:rl:";

        try {
            List<String> groupKeys = scanKeys(redis, groupBase + "*");
            List<String> privateKeys = scanKeys(redis, privateBase + "*");

            Map<String, GroupAccumulator> groups = new LinkedHashMap<>();
            for (String key : groupKeys) {
                String suffix = key.substring(groupBase.length());
                if (suffix.startsWith("rl:")) {
                    String gid = suffix.substring(3);
                    GroupAccumulator acc = groups.computeIfAbsent(gid, GroupAccumulator::new);
                    acc.minuteCount = parseLong(redis.opsForValue().get(key));
                    acc.minuteTtl = safeTtl(redis, key);
                } else if (suffix.startsWith("cd:")) {
                    String gid = suffix.substring(3);
                    GroupAccumulator acc = groups.computeIfAbsent(gid, GroupAccumulator::new);
                    acc.cooldownTtl = safeTtl(redis, key);
                } else if (suffix.startsWith("quota:")) {
                    String[] parts = suffix.substring(6).split(":", 2);
                    if (parts.length == 2 && today.equals(parts[1])) {
                        GroupAccumulator acc = groups.computeIfAbsent(parts[0], GroupAccumulator::new);
                        acc.dailyQuotaUsed = parseLong(redis.opsForValue().get(key));
                        acc.dailyQuotaTtl = safeTtl(redis, key);
                    }
                } else if (suffix.startsWith("img:")) {
                    String[] parts = suffix.substring(4).split(":", 2);
                    if (parts.length == 2 && today.equals(parts[1])) {
                        GroupAccumulator acc = groups.computeIfAbsent(parts[0], GroupAccumulator::new);
                        acc.imagegenUsed = parseLong(redis.opsForValue().get(key));
                    }
                } else if (suffix.startsWith("music:")) {
                    String[] parts = suffix.substring(6).split(":", 2);
                    if (parts.length == 2 && today.equals(parts[1])) {
                        GroupAccumulator acc = groups.computeIfAbsent(parts[0], GroupAccumulator::new);
                        acc.musicUsed = parseLong(redis.opsForValue().get(key));
                    }
                } else if (suffix.startsWith("chatter:")) {
                    String gid = suffix.substring(8);
                    GroupAccumulator acc = groups.computeIfAbsent(gid, GroupAccumulator::new);
                    acc.chatterWindowTtl = safeTtl(redis, key);
                } else if (suffix.startsWith("pro:")) {
                    String gid = suffix.substring(4);
                    GroupAccumulator acc = groups.computeIfAbsent(gid, GroupAccumulator::new);
                    acc.proactiveCooldownTtl = safeTtl(redis, key);
                }
            }

            List<RedisGuardsVO.GroupGuardItem> groupItems = groups.values().stream()
                    .map(GroupAccumulator::toVo)
                    .sorted(Comparator.comparingLong(RedisGuardsVO.GroupGuardItem::dailyQuotaUsed).reversed())
                    .toList();

            List<RedisGuardsVO.PrivateRateItem> privateItems = new ArrayList<>();
            for (String key : privateKeys) {
                String uid = key.substring(privateBase.length());
                privateItems.add(new RedisGuardsVO.PrivateRateItem(
                        BotMessageLogVO.maskId(uid, true),
                        parseLong(redis.opsForValue().get(key)),
                        safeTtl(redis, key)
                ));
            }
            privateItems.sort(Comparator.comparingLong(RedisGuardsVO.PrivateRateItem::minuteCount).reversed());

            return new RedisGuardsVO(
                    true,
                    onlineManageEnabled,
                    prefix,
                    groupKeys.size() + privateKeys.size(),
                    limits,
                    groupItems,
                    privateItems
            );
        } catch (Exception e) {
            log.warn("巡检 Redis 自保水位失败: {}", e.getMessage());
            return new RedisGuardsVO(false, onlineManageEnabled, prefix, 0, limits, List.of(), List.of());
        }
    }

    private static List<String> scanKeys(StringRedisTemplate redis, String pattern) {
        List<String> keys = new ArrayList<>();
        ScanOptions options = ScanOptions.scanOptions()
                .match(pattern)
                .count(SCAN_COUNT_HINT)
                .build();
        try (Cursor<String> cursor = redis.scan(options)) {
            while (cursor.hasNext() && keys.size() < MAX_SCAN_KEYS) {
                keys.add(cursor.next());
            }
        }
        return keys;
    }

    private static long safeTtl(StringRedisTemplate redis, String key) {
        Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
        return ttl == null || ttl < 0 ? 0L : ttl;
    }

    private static long parseLong(String val) {
        if (val == null || val.isBlank()) {
            return 0L;
        }
        try {
            return Long.parseLong(val.trim());
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }

    private static final class GroupAccumulator {
        private final String rawGroupId;
        private long minuteCount;
        private long minuteTtl;
        private long cooldownTtl;
        private long dailyQuotaUsed;
        private long dailyQuotaTtl;
        private long imagegenUsed;
        private long musicUsed;
        private long chatterWindowTtl;
        private long proactiveCooldownTtl;

        private GroupAccumulator(String rawGroupId) {
            this.rawGroupId = rawGroupId;
        }

        private RedisGuardsVO.GroupGuardItem toVo() {
            return new RedisGuardsVO.GroupGuardItem(
                    BotMessageLogVO.maskId(rawGroupId, true),
                    minuteCount,
                    minuteTtl,
                    cooldownTtl,
                    dailyQuotaUsed,
                    dailyQuotaTtl,
                    imagegenUsed,
                    musicUsed,
                    chatterWindowTtl,
                    proactiveCooldownTtl
            );
        }
    }
}
