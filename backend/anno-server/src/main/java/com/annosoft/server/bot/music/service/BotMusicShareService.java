package com.annosoft.server.bot.music.service;

import com.annosoft.onebot.client.OneBotClient;
import com.annosoft.redis.config.AnnoRedisProperties;
import com.annosoft.server.bot.BotTypingPauser;
import com.annosoft.server.bot.chat.BotChatContextStore;
import com.annosoft.server.bot.groupchat.service.BotGroupChatStore;
import com.annosoft.server.bot.music.client.NetEaseMusicClient;
import com.annosoft.server.bot.music.config.BotMusicSettings;
import com.annosoft.server.bot.record.service.BotMessageRecorder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 音乐卡片分享管道（[MUSIC:歌名 歌手] 标记 → 网易云搜歌 → 补发卡片），照 [DRAW] 画图模式：
 * <ul>
 *   <li>拆分：AI 回复里的 [MUSIC:歌名 歌手] 标记 →（纯文本, query）。标记必须配一句话，
 *       剥空视为沉默（群聊，与 [STICKER]/[DRAW] 同口径）；私聊允许只发卡片（助手直答点歌）；</li>
 *   <li>搜歌：{@link NetEaseMusicClient} 取第一条命中 id，交 NapCat [CQ:music,type=163,id=x]
 *       发音卡（NapCat 经第三方音卡签名服务转 JSON 卡片，群聊私聊同一转换器）；</li>
 *   <li>补发：文字/语音发出后独立第二条消息（同表情/画图策略），不过闸门（文字已记账），
 *       搜歌/发送失败只落库 failed 不影响文字；dry-run 不搜歌只打日志/落库；</li>
 *   <li>每日上限：每群每日超过 daily-limit-per-group 静默不分享（Redis 按天计数，同画图口径）；
 *       私聊不受此限（私聊限流已由 OneBotRateLimiter 兜底）。</li>
 * </ul>
 */
@Slf4j
@Service
@ConditionalOnProperty(prefix = "anno.music", name = "enabled", havingValue = "true")
@ConditionalOnBooleanProperty(prefix = "anno.onebot", name = "enabled")
public class BotMusicShareService {

    /**
     * AI 表达「想分享歌曲」的标记（回复末尾单独一行；歌名可能含空格/日文，DOTALL 兜住换行）
     */
    private static final Pattern MUSIC_MARKER =
            Pattern.compile("\\[MUSIC[:：](.*?)]", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /**
     * 音乐分享能力提示（群聊 assembleSystem / 私聊 askAi 共用，单一出处）：能力由代码拼装而非依赖库里
     * 的预设（预设是可替换人格文本，改库不该丢功能，同 SEARCH_HINT 口径）
     */
    public static final String MUSIC_HINT = """
            【音乐分享】聊到某首歌、或对方求歌/点歌时，在回复最后单独输出一行\
             [MUSIC:歌名 歌手]（如 [MUSIC:夜に駆ける YOASOBI]），系统会搜歌并单独补发一张可播放的音乐卡片；\
            歌名写准确（日语歌写日文原名），配一句话别只甩标记；这是点缀不是标配，大部分回复不需要""";

    /**
     * 上下文/落库里的分享占位前缀（bot 知道自己分享过哪首歌）
     */
    private static final String CONTEXT_PREFIX = "[音乐分享";

    /**
     * INCR 与首次 EXPIRE 必须 Lua 原子（同 BotGroupGate/BotImageGenService：两步间崩溃留永不过期 key）
     */
    private static final DefaultRedisScript<Long> INCR_SCRIPT = new DefaultRedisScript<>("""
            local count = redis.call('incr', KEYS[1])
            if count == 1 then
                redis.call('expire', KEYS[1], ARGV[1])
            end
            return count
            """, Long.class);

    private final NetEaseMusicClient musicClient;
    private final BotMusicSettings settings;
    private final OneBotClient oneBotClient;
    private final BotMessageRecorder recorder;
    private final BotGroupChatStore store;
    private final BotChatContextStore chatContextStore;
    private final StringRedisTemplate redis;
    private final String redisPrefix;

    public BotMusicShareService(NetEaseMusicClient musicClient, BotMusicSettings settings,
                                OneBotClient oneBotClient, BotMessageRecorder recorder,
                                BotGroupChatStore store, BotChatContextStore chatContextStore,
                                StringRedisTemplate redis, AnnoRedisProperties redisProperties) {
        this.musicClient = musicClient;
        this.settings = settings;
        this.oneBotClient = oneBotClient;
        this.recorder = recorder;
        this.store = store;
        this.chatContextStore = chatContextStore;
        this.redis = redis;
        this.redisPrefix = redisProperties.keyPrefix();
    }

    /**
     * 拆分结果：text 为剥标记后的纯文本；query 为 null 表示本次不分享（无标记/歌名为空）
     */
    public record ReplyWithMusic(String text, String query) {
    }

    /**
     * 拆分 AI 回复：剥 [MUSIC:歌名 歌手] 标记（大小写/全角冒号不敏感、可多处，取首处）。
     * 歌名为空时 query 置 null（文本照常剥离，防标记字面量进群/TTS）
     */
    public ReplyWithMusic split(String reply) {
        if (reply == null || !reply.contains("[")) {
            return new ReplyWithMusic(reply, null);
        }
        Matcher matcher = MUSIC_MARKER.matcher(reply);
        boolean wants = matcher.find();
        String text = wants ? MUSIC_MARKER.matcher(reply).replaceAll("").strip() : reply;
        if (!wants) {
            return new ReplyWithMusic(text, null);
        }
        String query = matcher.group(1) == null ? "" : matcher.group(1).strip();
        return query.isEmpty() ? new ReplyWithMusic(text, null) : new ReplyWithMusic(text, query);
    }

    /**
     * 群聊：文字/语音回复成功后补发音乐卡片（独立第二条，同表情补发策略）。
     * dryRun 沿用调试约定：不搜歌（第三方接口零调用），只打日志/落库 dry_run
     */
    public void sendCompanion(long groupId, long selfId, String query, boolean dryRun) {
        if (dryRun) {
            store.appendAssistant(groupId, CONTEXT_PREFIX + "]");
            recorder.recordGroupOut(selfId, groupId, CONTEXT_PREFIX + "] " + query, 0, BotMessageRecorder.STATUS_DRY_RUN);
            log.info("[dry-run] 音乐卡片未分享: groupId={}, query={}", groupId, query);
            return;
        }
        if (!reserveSlot(groupId)) {
            return; // 拦截原因已由 reserveSlot 打日志
        }
        NetEaseMusicClient.MusicSong song = musicClient.searchFirst(query);
        if (song == null) {
            recorder.recordGroupOut(selfId, groupId, CONTEXT_PREFIX + "] " + query, 0, BotMessageRecorder.STATUS_FAILED);
            log.warn("音乐分享搜歌无结果: groupId={}, query={}", groupId, query);
            return;
        }
        String token = contextToken(song);
        BotTypingPauser.beforeSticker(); // 文字发出后「找歌分享」的间隔
        Long messageId = oneBotClient.sendGroupMsg(groupId, "[CQ:music,type=163,id=" + song.id() + "]");
        if (messageId == null) {
            recorder.recordGroupOut(selfId, groupId, token, 0, BotMessageRecorder.STATUS_FAILED);
            log.warn("音乐卡片发送失败: groupId={}, song={}", groupId, song.title());
            return;
        }
        store.rememberOwnMessage(groupId, messageId);
        store.appendAssistant(groupId, token);
        recorder.recordGroupOut(selfId, groupId, token, messageId, BotMessageRecorder.STATUS_OK);
        log.info("音乐卡片已补发: groupId={}, song={}, messageId={}", groupId, song.title(), messageId);
    }

    /**
     * 私聊：文字回复成功后补发音乐卡片。私聊无闸门/每日限额（限流已由 OneBotRateLimiter 兜底），
     * 无打字延迟（私聊即时）；sendPrivateMsg 无 message_id 返回，落库同既有私聊文字口径记 ok
     */
    public void sendPrivateCompanion(long userId, String query) {
        NetEaseMusicClient.MusicSong song = musicClient.searchFirst(query);
        if (song == null) {
            recorder.recordPrivateOut(userId, CONTEXT_PREFIX + "] " + query, BotMessageRecorder.STATUS_FAILED);
            log.warn("私聊音乐分享搜歌无结果: userId={}, query={}", userId, query);
            return;
        }
        String token = contextToken(song);
        oneBotClient.sendPrivateMsg(userId, "[CQ:music,type=163,id=" + song.id() + "]");
        chatContextStore.appendAssistant(userId, token);
        recorder.recordPrivateOut(userId, token, BotMessageRecorder.STATUS_OK);
        log.info("私聊音乐卡片已补发: userId={}, song={}", userId, song.title());
    }

    /**
     * 上下文/落库占位：[音乐分享: 歌名 - 歌手]（歌手为空省略）
     */
    private static String contextToken(NetEaseMusicClient.MusicSong song) {
        String artist = song.artist() == null || song.artist().isBlank() ? "" : " - " + song.artist();
        return CONTEXT_PREFIX + ": " + song.title() + artist + "]";
    }

    /**
     * 额度预约（分享前 INCR）：当日计数超上限返回 false 并打日志。
     * key 带日期后缀跨天自然归零，TTL 86400 双保险（同画图日配额写法）
     */
    private boolean reserveSlot(long groupId) {
        Long count = redis.execute(INCR_SCRIPT, List.of(quotaKey(groupId)), "86400");
        if (count != null && count > settings.current().dailyLimitPerGroup()) {
            log.info("音乐分享拦截(每日上限 {}/{}): groupId={}", count, settings.current().dailyLimitPerGroup(), groupId);
            return false;
        }
        return true;
    }

    private String quotaKey(long groupId) {
        return redisPrefix + "onebot:grp-music:" + groupId + ":" + LocalDate.now();
    }
}