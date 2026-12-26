package com.annosoft.server.bot.sing.service;

import com.annosoft.onebot.client.OneBotClient;
import com.annosoft.redis.config.AnnoRedisProperties;
import com.annosoft.server.bot.BotTypingPauser;
import com.annosoft.server.bot.chat.BotChatContextStore;
import com.annosoft.server.bot.groupchat.service.BotGroupChatStore;
import com.annosoft.server.bot.music.client.NetEaseMusicClient;
import com.annosoft.server.bot.music.service.BotMusicShareService;
import com.annosoft.server.bot.record.service.BotMessageRecorder;
import com.annosoft.server.bot.sing.config.BotSingSettings;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 点唱歌声管道（[SING:歌名 歌手] 标记 → 网易云搜歌/歌词选副歌/下载原曲 → 局域网台式机歌声服务 → 补发语音条）：
 * <ul>
 *   <li>拆分：AI 回复里的 [SING:歌名 歌手] 标记 →（纯文本, query）；标记必须配一句话，剥空视为沉默
 *       （与 [MUSIC]/[DRAW] 同口径）；服务未就绪（base-url 未配置）时同样剥离但不触发；</li>
 *   <li>异步：文字回复发出后虚拟线程执行（台式机首次 1~3 分钟），成功后作为独立第二条语音消息补发
 *       （CQ:record base64，同 TTS 口径；不过闸门，文字已记账）；</li>
 *   <li>流程：搜歌 → 缓存命中直发 → 健康检查 → 歌词选副歌起点 → 下载原曲 → 调台式机 /sing →
 *       成功落盘缓存（{store-dir}/{voice}/{songId}.mp3，同歌同音色秒回）→ 发语音；</li>
 *   <li>降级：搜歌后任何一步失败（VIP/无版权拿不到原曲、台式机关机/在打游戏占显存、生成失败）
 *       落库 failed，并降级补发音乐卡片（音乐分享开启时）；dry-run 不搜歌不调服务；</li>
 *   <li>每日上限：每群每日超过 daily-limit-per-group 静默不点唱（Redis 按天计数，同画图/音卡口径）；
 *       私聊不受此限（私聊限流已由 OneBotRateLimiter 兜底）。</li>
 * </ul>
 */
@Slf4j
@Service
@ConditionalOnProperty(prefix = "anno.sing", name = "enabled", havingValue = "true")
@ConditionalOnBooleanProperty(prefix = "anno.onebot", name = "enabled")
public class BotSingService {

    /**
     * AI 表达「想唱某首歌」的标记（回复末尾单独一行；歌名可能含空格/日文，DOTALL 兜住换行）
     */
    private static final Pattern SING_MARKER =
            Pattern.compile("\\[SING[:：](.*?)]", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /**
     * 点唱能力提示（群聊 assembleSystem / 私聊 askAi 共用，单一出处）：能力由代码拼装而非依赖库里
     * 的预设（预设是可替换人格文本，改库不该丢功能，同 MUSIC_HINT 口径）
     */
    public static final String SING_HINT = "\n\n【点唱】群友点歌/想听你唱歌时，在回复最后单独输出一行"
            + " [SING:歌名 歌手]（如 [SING:夜に駆ける YOASOBI]），系统会找原曲用你的音色唱一段副歌，"
            + "过一会儿单独补发语音条；歌名写准确（日语歌写日文原名），配一句话别只甩标记；"
            + "这是点缀不是标配，大部分回复不需要（已有歌名时优先点唱而不是分享音乐卡片）";

    /**
     * 上下文/落库里的点唱占位前缀（bot 知道自己给谁唱过哪首歌）
     */
    private static final String CONTEXT_PREFIX = "[点唱";

    /**
     * INCR 与首次 EXPIRE 必须 Lua 原子（同 BotGroupGate/BotMusicShareService：两步间崩溃留永不过期 key）
     */
    private static final DefaultRedisScript<Long> INCR_SCRIPT = new DefaultRedisScript<>("""
            local count = redis.call('incr', KEYS[1])
            if count == 1 then
                redis.call('expire', KEYS[1], ARGV[1])
            end
            return count
            """, Long.class);

    private final NetEaseMusicClient musicClient;
    private final SingCoverService coverService;
    private final BotSingSettings settings;
    private final OneBotClient oneBotClient;
    private final BotMessageRecorder recorder;
    private final BotGroupChatStore store;
    private final BotChatContextStore chatContextStore;
    private final BotMusicShareService musicShare;
    private final StringRedisTemplate redis;
    private final String redisPrefix;

    public BotSingService(NetEaseMusicClient musicClient, SingCoverService coverService, BotSingSettings settings,
                         OneBotClient oneBotClient, BotMessageRecorder recorder, BotGroupChatStore store,
                         BotChatContextStore chatContextStore, ObjectProvider<BotMusicShareService> musicShare,
                         StringRedisTemplate redis, AnnoRedisProperties redisProperties) {
        this.musicClient = musicClient;
        this.coverService = coverService;
        this.settings = settings;
        this.oneBotClient = oneBotClient;
        this.recorder = recorder;
        this.store = store;
        this.chatContextStore = chatContextStore;
        this.musicShare = musicShare.getIfAvailable(); // 音乐卡片关闭时为 null，失败时无降级卡片可发
        this.redis = redis;
        this.redisPrefix = redisProperties.keyPrefix();
    }

    /**
     * 拆分结果：text 为剥标记后的纯文本；query 为 null 表示本次不点唱（未就绪/无标记/歌名为空）
     */
    public record ReplyWithSing(String text, String query) {
    }

    /**
     * 拆分 AI 回复：剥 [SING:歌名 歌手] 标记（大小写/全角冒号不敏感、可多处，取首处）。
     * 歌名为空或服务未就绪时 query 置 null（文本照常剥离，防标记字面量进群/TTS）
     */
    public ReplyWithSing split(String reply) {
        if (reply == null || !reply.contains("[")) {
            return new ReplyWithSing(reply, null);
        }
        Matcher matcher = SING_MARKER.matcher(reply);
        boolean wants = matcher.find();
        String text = wants ? SING_MARKER.matcher(reply).replaceAll("").strip() : reply;
        if (!wants || !isReady()) {
            return new ReplyWithSing(text, null);
        }
        String query = matcher.group(1) == null ? "" : matcher.group(1).strip();
        return query.isEmpty() ? new ReplyWithSing(text, null) : new ReplyWithSing(text, query);
    }

    /**
     * 提示词拼装开关：开关打开且配置了台式机服务地址才向 AI 宣告点唱能力
     */
    public boolean isReady() {
        return coverService.isReady();
    }

    /**
     * 群聊：文字回复成功后异步点唱并补发语音条（独立第二条，同表情/画图策略）。
     * dryRun 沿用调试约定：不搜歌不调台式机（零外部调用），只打日志/落库 dry_run
     */
    public void sendCompanion(long groupId, long selfId, String query, boolean dryRun) {
        if (dryRun) {
            store.appendAssistant(groupId, CONTEXT_PREFIX + "]");
            recorder.recordGroupOut(selfId, groupId, CONTEXT_PREFIX + "] " + query, 0, BotMessageRecorder.STATUS_DRY_RUN);
            log.info("[dry-run] 点唱未生成: groupId={}, query={}", groupId, query);
            return;
        }
        Thread.ofVirtual().name("sing-").start(() -> singAndSend(groupId, selfId, query));
    }

    private void singAndSend(long groupId, long selfId, String query) {
        if (!reserveSlot(groupId)) {
            return; // 拦截原因已由 reserveSlot 打日志
        }
        NetEaseMusicClient.MusicSong song = musicClient.searchFirst(query);
        if (song == null) {
            recorder.recordGroupOut(selfId, groupId, CONTEXT_PREFIX + "] " + query, 0, BotMessageRecorder.STATUS_FAILED);
            log.warn("点唱搜歌无结果: groupId={}, query={}", groupId, query);
            return;
        }
        String token = contextToken(song);
        byte[] audio = fetchCover(song, "group=" + groupId);
        if (audio == null) {
            recorder.recordGroupOut(selfId, groupId, token, 0, BotMessageRecorder.STATUS_FAILED);
            fallbackGroup(groupId, selfId, query);
            return;
        }
        BotTypingPauser.beforeSticker(); // 文字发出后「酝酿好开口唱」的间隔
        Long messageId = oneBotClient.sendGroupMsg(groupId, recordCq(audio));
        if (messageId == null) {
            recorder.recordGroupOut(selfId, groupId, token, 0, BotMessageRecorder.STATUS_FAILED);
            log.warn("点唱语音发送失败: groupId={}, song={}", groupId, song.title());
            return;
        }
        store.rememberOwnMessage(groupId, messageId);
        store.appendAssistant(groupId, token);
        recorder.recordGroupOut(selfId, groupId, token, messageId, BotMessageRecorder.STATUS_OK);
        log.info("点唱已补发: groupId={}, song={}, voice={}, bytes={}, messageId={}",
                groupId, song.title(), coverService.effectiveVoiceId(null), audio.length, messageId);
    }

    /**
     * 私聊：搜歌后异步点唱补发语音条；失败降级音乐卡片。
     * 私聊无闸门/每日限额（限流已由 OneBotRateLimiter 兜底），sendPrivateMsg 无 message_id 返回，落库同既有私聊口径
     */
    public void sendPrivateCompanion(long userId, String query) {
        Thread.ofVirtual().name("sing-").start(() -> {
            NetEaseMusicClient.MusicSong song = musicClient.searchFirst(query);
            if (song == null) {
                recorder.recordPrivateOut(userId, CONTEXT_PREFIX + "] " + query, BotMessageRecorder.STATUS_FAILED);
                log.warn("私聊点唱搜歌无结果: userId={}, query={}", userId, query);
                return;
            }
            String token = contextToken(song);
            byte[] audio = fetchCover(song, "private=" + userId);
            if (audio == null) {
                recorder.recordPrivateOut(userId, token, BotMessageRecorder.STATUS_FAILED);
                if (musicShare != null) {
                    log.info("私聊点唱失败，降级补发音乐卡片: userId={}, query={}", userId, query);
                    musicShare.sendPrivateCompanion(userId, query);
                }
                return;
            }
            oneBotClient.sendPrivateMsg(userId, recordCq(audio));
            chatContextStore.appendAssistant(userId, token);
            recorder.recordPrivateOut(userId, token, BotMessageRecorder.STATUS_OK);
            log.info("私聊点唱已补发: userId={}, song={}, voice={}, bytes={}",
                    userId, song.title(), coverService.effectiveVoiceId(null), audio.length);
        });
    }

    /**
     * 取翻唱 mp3 字节：本地缓存优先；未命中委托 {@link SingCoverService} 生成（健康检查/选副歌/下载/台式机）。
     * 任一步失败返回 null（原因已打日志），由调用方降级；缓存命中不走网络
     */
    private byte[] fetchCover(NetEaseMusicClient.MusicSong song, String logScene) {
        String voiceId = coverService.effectiveVoiceId(null);
        byte[] cached = readCache(voiceId, song.id());
        if (cached != null) {
            log.info("点唱缓存命中: {} songId={}, voice={}", logScene, song.id(), voiceId);
            return cached;
        }
        SingCoverService.CoverResult result = coverService.generate(song, null, null, null, null);
        if (!result.ok()) {
            log.warn("点唱生成失败: {} songId={}, code={}, message={}",
                    logScene, song.id(), result.errorCode(), abbreviate(result.errorMessage()));
            return null;
        }
        writeCache(voiceId, song.id(), result.audio());
        log.info("点唱生成完成: {} songId={}, voice={}, start={}s, duration={}s, steps={}, bytes={}, elapsed={}ms",
                logScene, song.id(), voiceId, result.startSec(), result.durationSec(), result.diffusionSteps(),
                result.audio().length, result.elapsedMs());
        return result.audio();
    }

    private void fallbackGroup(long groupId, long selfId, String query) {
        if (musicShare != null) {
            log.info("点唱失败，降级补发音乐卡片: groupId={}, query={}", groupId, query);
            musicShare.sendCompanion(groupId, selfId, query, false);
        }
    }

    /**
     * 额度预约（点唱前 INCR）：当日计数超上限返回 false 并打日志。
     * key 带日期后缀跨天自然归零，TTL 86400 双保险（同画图/音卡日配额写法）；缓存命中同样消耗额度防刷
     */
    private boolean reserveSlot(long groupId) {
        Long count = redis.execute(INCR_SCRIPT, List.of(quotaKey(groupId)), "86400");
        if (count != null && count > settings.current().dailyLimitPerGroup()) {
            log.info("点唱拦截(每日上限 {}/{}): groupId={}",
                    count, settings.current().dailyLimitPerGroup(), groupId);
            return false;
        }
        return true;
    }

    private String quotaKey(long groupId) {
        return redisPrefix + "onebot:grp-sing:" + groupId + ":" + LocalDate.now();
    }

    private Path cacheFile(String voiceId, long songId) {
        String storeDir = settings.current().storeDir();
        String dir = storeDir == null || storeDir.isBlank() ? "data/bot-songs" : storeDir.strip();
        return Path.of(dir, voiceId, songId + ".mp3");
    }

    private byte[] readCache(String voiceId, long songId) {
        Path file = cacheFile(voiceId, songId);
        try {
            if (Files.isRegularFile(file) && Files.size(file) > 0) {
                return Files.readAllBytes(file);
            }
        } catch (Exception e) {
            log.warn("点唱缓存读取失败（忽略缓存重走生成）: {}", file, e);
        }
        return null;
    }

    private void writeCache(String voiceId, long songId, byte[] audio) {
        Path file = cacheFile(voiceId, songId);
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, audio);
        } catch (Exception e) {
            log.warn("点唱缓存写入失败（不影响发送）: {}", file, e);
        }
    }

    /**
     * 发送用 record CQ：base64 形态（协议端从请求体拿字节，同 TTS 口径）
     */
    private static String recordCq(byte[] audio) {
        return "[CQ:record,file=base64://" + Base64.getEncoder().encodeToString(audio) + "]";
    }

    /**
     * 上下文/落库占位：[点唱: 歌名 - 歌手]（歌手为空省略）
     */
    private static String contextToken(NetEaseMusicClient.MusicSong song) {
        String artist = song.artist() == null || song.artist().isBlank() ? "" : " - " + song.artist();
        return CONTEXT_PREFIX + ": " + song.title() + artist + "]";
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        String oneLine = text.replace('\n', ' ').strip();
        return oneLine.length() <= 120 ? oneLine : oneLine.substring(0, 120) + "...";
    }
}
