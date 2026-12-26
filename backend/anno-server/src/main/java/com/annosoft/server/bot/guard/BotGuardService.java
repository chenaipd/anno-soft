package com.annosoft.server.bot.guard;

import com.annosoft.redis.config.AnnoRedisProperties;
import com.annosoft.server.bot.groupchat.config.GroupChatProperties;
import com.annosoft.server.bot.groupchat.config.GroupChatSettings;
import com.annosoft.server.bot.imagegen.config.BotImageGenProperties;
import com.annosoft.server.bot.imagegen.config.BotImageGenSettings;
import com.annosoft.server.bot.music.config.BotMusicProperties;
import com.annosoft.server.bot.music.config.BotMusicSettings;
import com.annosoft.server.bot.sing.config.BotSingProperties;
import com.annosoft.server.bot.sing.config.BotSingSettings;
import com.annosoft.server.bot.persona.persistence.BotGroupProfileEntity;
import com.annosoft.server.bot.persona.persistence.BotGroupProfileMapper;
import com.annosoft.server.bot.record.vo.BotMessageLogVO;
import com.annosoft.server.bot.voice.config.BotVoiceProperties;
import com.annosoft.server.bot.voice.config.BotVoiceSettings;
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
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 自保雷达数据聚合（只读）：一次 SCAN 扫出群聊相关 Redis 计数键（rl / cd / quota / img / music / sing /
 * chatter / pro），结合群档案与 known 群集合拼成每群防护卡；阈值取各 SettingsDomain 热值。
 * 严格 SCAN 不用 KEYS；Redis 不可用时回落群档案空计数，不阻塞页面。
 */
@Slf4j
@Service
public class BotGuardService {

    private static final int MAX_SCAN_KEYS = 500;
    private static final int SCAN_COUNT_HINT = 100;
    private static final int PRIVATE_LIMIT_PER_MINUTE = 10;

    private final ObjectProvider<StringRedisTemplate> redisProvider;
    private final ObjectProvider<AnnoRedisProperties> redisPropsProvider;
    private final ObjectProvider<GroupChatSettings> groupSettingsProvider;
    private final ObjectProvider<BotImageGenSettings> imageGenSettingsProvider;
    private final ObjectProvider<BotMusicSettings> musicSettingsProvider;
    private final ObjectProvider<BotSingSettings> singSettingsProvider;
    private final ObjectProvider<BotVoiceSettings> voiceSettingsProvider;
    private final ObjectProvider<BotGroupProfileMapper> profileMapperProvider;

    public BotGuardService(ObjectProvider<StringRedisTemplate> redisProvider,
                           ObjectProvider<AnnoRedisProperties> redisPropsProvider,
                           ObjectProvider<GroupChatSettings> groupSettingsProvider,
                           ObjectProvider<BotImageGenSettings> imageGenSettingsProvider,
                           ObjectProvider<BotMusicSettings> musicSettingsProvider,
                           ObjectProvider<BotSingSettings> singSettingsProvider,
                           ObjectProvider<BotVoiceSettings> voiceSettingsProvider,
                           ObjectProvider<BotGroupProfileMapper> profileMapperProvider) {
        this.redisProvider = redisProvider;
        this.redisPropsProvider = redisPropsProvider;
        this.groupSettingsProvider = groupSettingsProvider;
        this.imageGenSettingsProvider = imageGenSettingsProvider;
        this.musicSettingsProvider = musicSettingsProvider;
        this.singSettingsProvider = singSettingsProvider;
        this.voiceSettingsProvider = voiceSettingsProvider;
        this.profileMapperProvider = profileMapperProvider;
    }

    public BotGuardOverviewVO overview() {
        long started = System.currentTimeMillis();
        AnnoRedisProperties redisProps = redisPropsProvider.getIfAvailable();
        String prefix = redisProps != null && redisProps.keyPrefix() != null ? redisProps.keyPrefix() : "";

        GroupChatSettings groupSettings = groupSettingsProvider.getIfAvailable();
        GroupChatProperties groupProps = groupSettings != null ? groupSettings.current() : null;
        BotImageGenSettings imageGenSettings = imageGenSettingsProvider.getIfAvailable();
        BotMusicSettings musicSettings = musicSettingsProvider.getIfAvailable();
        BotSingSettings singSettings = singSettingsProvider.getIfAvailable();
        BotVoiceSettings voiceSettings = voiceSettingsProvider.getIfAvailable();
        BotImageGenProperties imgProps = imageGenSettings != null ? imageGenSettings.current() : null;
        BotMusicProperties musicProps = musicSettings != null ? musicSettings.current() : null;
        BotSingProperties singProps = singSettings != null ? singSettings.current() : null;
        BotVoiceProperties voiceProps = voiceSettings != null ? voiceSettings.current() : null;

        BotGuardOverviewVO.Limits limits = new BotGuardOverviewVO.Limits(
                groupProps == null || groupProps.enabled(),
                groupProps != null ? groupProps.repliesPerMinute() : 4,
                groupProps != null ? groupProps.cooldownSeconds() : 60,
                groupProps != null ? groupProps.dailyQuota() : 200,
                groupProps != null ? groupProps.contextWindowMinutes() : 5,
                groupProps == null || groupProps.chatter(),
                groupProps != null ? groupProps.chatterDecisionIntervalSeconds() : 60,
                groupProps != null ? groupProps.chatterMinHumanMessages() : 8,
                groupProps != null ? groupProps.chatterMinIntervalSeconds() : 180,
                groupProps != null ? groupProps.chatterProbability() : 0.65,
                groupProps != null && groupProps.proactiveEnabled(),
                groupProps != null ? groupProps.proactiveCheckSeconds() : 300,
                groupProps != null ? groupProps.proactiveMinIntervalMinutes() : 45,
                groupProps != null ? groupProps.proactiveProbability() : 0.3,
                groupProps != null ? groupProps.proactiveQuietHours() : "00:00-08:00",
                imgProps != null && imgProps.enabled(),
                imgProps != null ? imgProps.provider() : "local",
                imgProps != null ? imgProps.dailyLimitPerGroup() : 10,
                musicProps != null && musicProps.enabled(),
                musicProps != null ? musicProps.dailyLimitPerGroup() : 10,
                singProps != null && singProps.enabled(),
                singProps != null ? singProps.dailyLimitPerGroup() : 3,
                voiceProps != null && voiceProps.enabled(),
                voiceProps != null ? voiceProps.provider() : "gptsovits",
                PRIVATE_LIMIT_PER_MINUTE,
                groupProps != null ? groupProps.wakeWords() : List.of("anno"));

        Map<Long, BotGroupProfileEntity> profiles = loadProfiles();
        Map<Long, GroupAccumulator> accumulators = new LinkedHashMap<>();
        for (Map.Entry<Long, BotGroupProfileEntity> entry : profiles.entrySet()) {
            accumulators.put(entry.getKey(), new GroupAccumulator(entry.getKey()));
        }

        boolean redisAvailable = false;
        int scannedKeys = 0;
        List<BotGuardOverviewVO.PrivateLimit> privates = new ArrayList<>();
        StringRedisTemplate redis = redisProvider.getIfAvailable();
        if (redis != null) {
            try {
                String knownKey = prefix + "onebot:grp-known";
                Set<String> knownGroups = redis.opsForSet().members(knownKey);
                if (knownGroups != null) {
                    for (String raw : knownGroups) {
                        Long gid = parseLongOrNull(raw);
                        if (gid != null && gid > 0) {
                            accumulators.computeIfAbsent(gid, GroupAccumulator::new);
                        }
                    }
                }
                String today = LocalDate.now().toString();
                String groupBase = prefix + "onebot:grp-";
                List<String> groupKeys = scanKeys(redis, groupBase + "*");
                List<String> privateKeys = scanKeys(redis, prefix + "onebot:rl:*");
                scannedKeys = groupKeys.size() + privateKeys.size();
                for (String key : groupKeys) {
                    if (!key.startsWith(groupBase)) {
                        continue;
                    }
                    String suffix = key.substring(groupBase.length());
                    if (suffix.startsWith("rl:")) {
                        Long gid = parseLongOrNull(suffix.substring(3));
                        if (gid != null) {
                            GroupAccumulator acc = accumulators.computeIfAbsent(gid, GroupAccumulator::new);
                            acc.minuteUsed = parseLong(redis.opsForValue().get(key));
                            acc.minuteTtl = safeTtl(redis, key);
                        }
                    } else if (suffix.startsWith("cd:")) {
                        Long gid = parseLongOrNull(suffix.substring(3));
                        if (gid != null) {
                            GroupAccumulator acc = accumulators.computeIfAbsent(gid, GroupAccumulator::new);
                            acc.cooldownTtl = safeTtl(redis, key);
                        }
                    } else if (suffix.startsWith("quota:")) {
                        String[] parts = suffix.substring(6).split(":", 2);
                        if (parts.length == 2 && today.equals(parts[1])) {
                            Long gid = parseLongOrNull(parts[0]);
                            if (gid != null) {
                                GroupAccumulator acc = accumulators.computeIfAbsent(gid, GroupAccumulator::new);
                                acc.dailyUsed = parseLong(redis.opsForValue().get(key));
                                acc.dailyTtl = safeTtl(redis, key);
                            }
                        }
                    } else if (suffix.startsWith("img:")) {
                        String[] parts = suffix.substring(4).split(":", 2);
                        if (parts.length == 2 && today.equals(parts[1])) {
                            Long gid = parseLongOrNull(parts[0]);
                            if (gid != null) {
                                GroupAccumulator acc = accumulators.computeIfAbsent(gid, GroupAccumulator::new);
                                acc.imagegenUsed = parseLong(redis.opsForValue().get(key));
                                acc.imagegenTtl = safeTtl(redis, key);
                            }
                        }
                    } else if (suffix.startsWith("music:")) {
                        String[] parts = suffix.substring(6).split(":", 2);
                        if (parts.length == 2 && today.equals(parts[1])) {
                            Long gid = parseLongOrNull(parts[0]);
                            if (gid != null) {
                                GroupAccumulator acc = accumulators.computeIfAbsent(gid, GroupAccumulator::new);
                                acc.musicUsed = parseLong(redis.opsForValue().get(key));
                                acc.musicTtl = safeTtl(redis, key);
                            }
                        }
                    } else if (suffix.startsWith("sing:")) {
                        String[] parts = suffix.substring(5).split(":", 2);
                        if (parts.length == 2 && today.equals(parts[1])) {
                            Long gid = parseLongOrNull(parts[0]);
                            if (gid != null) {
                                GroupAccumulator acc = accumulators.computeIfAbsent(gid, GroupAccumulator::new);
                                acc.singUsed = parseLong(redis.opsForValue().get(key));
                                acc.singTtl = safeTtl(redis, key);
                            }
                        }
                    } else if (suffix.startsWith("chatter:")) {
                        Long gid = parseLongOrNull(suffix.substring(8));
                        if (gid != null) {
                            GroupAccumulator acc = accumulators.computeIfAbsent(gid, GroupAccumulator::new);
                            acc.chatterTtl = safeTtl(redis, key);
                        }
                    } else if (suffix.startsWith("pro:")) {
                        Long gid = parseLongOrNull(suffix.substring(4));
                        if (gid != null) {
                            GroupAccumulator acc = accumulators.computeIfAbsent(gid, GroupAccumulator::new);
                            acc.proactiveTtl = safeTtl(redis, key);
                        }
                    }
                }
                String privateBase = prefix + "onebot:rl:";
                for (String key : privateKeys) {
                    if (!key.startsWith(privateBase)) {
                        continue;
                    }
                    String uid = key.substring(privateBase.length());
                    privates.add(new BotGuardOverviewVO.PrivateLimit(
                            BotMessageLogVO.maskId(uid, true),
                            parseLong(redis.opsForValue().get(key)),
                            safeTtl(redis, key)));
                }
                privates.sort(Comparator.comparingLong(BotGuardOverviewVO.PrivateLimit::minuteUsed).reversed());
                if (privates.size() > 12) {
                    privates = new ArrayList<>(privates.subList(0, 12));
                }
                redisAvailable = true;
            } catch (Exception e) {
                log.warn("自保雷达扫描 Redis 失败: {}", e.getMessage());
                redisAvailable = false;
            }
        }

        List<BotGuardOverviewVO.GroupCard> groups = new ArrayList<>(accumulators.size());
        for (GroupAccumulator acc : accumulators.values()) {
            BotGroupProfileEntity profile = profiles.get(acc.groupId);
            groups.add(new BotGuardOverviewVO.GroupCard(
                    acc.groupId,
                    profile == null ? null : profile.getGroupName(),
                    profile == null ? null : profile.getPresetKey(),
                    profile != null,
                    groupProps != null && groupProps.dryRunGroups().contains(acc.groupId),
                    groupProps != null && groupProps.voiceAllGroups().contains(acc.groupId),
                    acc.minuteUsed, acc.minuteTtl,
                    acc.cooldownTtl,
                    acc.dailyUsed, acc.dailyTtl,
                    acc.imagegenUsed, acc.imagegenTtl,
                    acc.musicUsed, acc.musicTtl,
                    acc.singUsed, acc.singTtl,
                    acc.chatterTtl,
                    acc.proactiveTtl));
        }
        groups.sort(Comparator.comparingLong(BotGuardOverviewVO.GroupCard::dailyUsed).reversed()
                .thenComparingLong(BotGuardOverviewVO.GroupCard::groupId));

        return new BotGuardOverviewVO(
                System.currentTimeMillis(),
                redisAvailable,
                prefix,
                scannedKeys,
                System.currentTimeMillis() - started,
                limits,
                groups,
                privates);
    }

    private Map<Long, BotGroupProfileEntity> loadProfiles() {
        BotGroupProfileMapper mapper = profileMapperProvider.getIfAvailable();
        Map<Long, BotGroupProfileEntity> map = new LinkedHashMap<>();
        if (mapper == null) {
            return map;
        }
        try {
            List<BotGroupProfileEntity> rows = mapper.selectList(null);
            if (rows != null) {
                for (BotGroupProfileEntity row : rows) {
                    if (row != null && row.getGroupId() != null) {
                        map.put(row.getGroupId(), row);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("自保雷达读取群档案失败: {}", e.getMessage());
        }
        return map;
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

    private static Long parseLongOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static final class GroupAccumulator {
        private final long groupId;
        private long minuteUsed;
        private long minuteTtl;
        private long cooldownTtl;
        private long dailyUsed;
        private long dailyTtl;
        private long imagegenUsed;
        private long imagegenTtl;
        private long musicUsed;
        private long musicTtl;
        private long singUsed;
        private long singTtl;
        private long chatterTtl;
        private long proactiveTtl;

        private GroupAccumulator(long groupId) {
            this.groupId = groupId;
        }
    }
}
