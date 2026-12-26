package com.annosoft.server.bot.sing.service;

import com.annosoft.server.bot.music.client.NetEaseMusicClient;
import com.annosoft.server.bot.sing.client.SingServiceClient;
import com.annosoft.server.bot.sing.config.BotSingSettings;
import com.annosoft.server.bot.sing.support.AudioClimaxPicker;
import com.annosoft.server.bot.sing.support.LyricChorusPicker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.regex.Pattern;

/**
 * 点唱翻唱生成核心（bot 点唱与前端点唱台共用，不依赖 onebot 开关）：
 * 台式机健康检查 → 下载网易云原曲 → 音频能量扫描选高潮段（ffmpeg 解码失败回退歌词副歌识别）→
 * 调台式机 /sing → 返回 mp3 字节。
 * 只负责「生成出一段翻唱」，不含缓存/限额/发送——bot 侧负责群聊缓存与语音下发，点唱台负责落历史；
 * 失败返回带 errorCode/errorMessage 的结果对象，由调用方决定如何提示或降级。
 */
@Slf4j
@Service
@ConditionalOnProperty(prefix = "anno.sing", name = "enabled", havingValue = "true")
public class SingCoverService {

    /**
     * 台式机 voices/ 下的音色名（只允许安全字符，防路径穿越）
     */
    private static final Pattern VOICE_ID_RE = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");

    private static final String FALLBACK_VOICE_ID = "demo";

    private final NetEaseMusicClient musicClient;
    private final SingServiceClient singClient;
    private final BotSingSettings settings;

    public SingCoverService(NetEaseMusicClient musicClient, SingServiceClient singClient, BotSingSettings settings) {
        this.musicClient = musicClient;
        this.singClient = singClient;
        this.settings = settings;
    }

    /**
     * 生成结果：ok() 时 audio 为翻唱 mp3；失败时 errorCode/errorMessage 说明原因（不抛异常）
     */
    public record CoverResult(byte[] audio, String voiceId, int startSec, int durationSec, int diffusionSteps,
                              long elapsedMs, long serverElapsedMs, String errorCode, String errorMessage) {

        public boolean ok() {
            return audio != null && audio.length > 0;
        }

        static CoverResult fail(String errorCode, String errorMessage) {
            return new CoverResult(null, null, 0, 0, 0, 0, -1, errorCode, errorMessage);
        }
    }

    public boolean isReady() {
        return singClient.isConfigured();
    }

    /**
     * 有效音色名：显式指定且合法优先，其次配置 voice-id，最后回退 demo
     */
    public String effectiveVoiceId(String override) {
        if (override != null && VOICE_ID_RE.matcher(override.strip()).matches()) {
            return override.strip();
        }
        String configured = settings.current().voiceId();
        if (configured != null && VOICE_ID_RE.matcher(configured.strip()).matches()) {
            return configured.strip();
        }
        log.warn("点唱 voice-id 配置非法，回退 {}: {}", FALLBACK_VOICE_ID, configured);
        return FALLBACK_VOICE_ID;
    }

    public int defaultClipSeconds() {
        return Math.max(5, Math.min(120, settings.current().clipDurationSeconds()));
    }

    public int defaultDiffusionSteps() {
        return Math.max(10, Math.min(50, settings.current().diffusionSteps()));
    }

    /**
     * 生成翻唱片段（同步阻塞，调用方在虚拟线程或 HTTP 请求线程执行）
     *
     * @param voiceIdOverride        指定音色（null 用配置默认）
     * @param startSecOverride       指定起点秒（null 按歌词重复段自动选副歌）
     * @param durationSecOverride    指定时长秒（null 用配置默认，裁剪到 5~120）
     * @param diffusionStepsOverride 指定扩散步数（null 用配置默认，裁剪到 10~50）
     */
    public CoverResult generate(NetEaseMusicClient.MusicSong song, String voiceIdOverride,
                                Integer startSecOverride, Integer durationSecOverride, Integer diffusionStepsOverride) {
        if (!isReady()) {
            return CoverResult.fail("not_configured", "anno.sing.base-url 未配置");
        }
        SingServiceClient.Health health = singClient.health();
        if (health == null) {
            return CoverResult.fail("unreachable", "台式机歌声服务不可达（未开机/服务未起/防火墙）");
        }
        if (health.busy()) {
            return CoverResult.fail("busy", "台式机正在唱另一首");
        }
        String voiceId = effectiveVoiceId(voiceIdOverride);
        int durationSec = clamp(durationSecOverride == null ? defaultClipSeconds() : durationSecOverride, 5, 120);
        int steps = clamp(diffusionStepsOverride == null ? defaultDiffusionSteps() : diffusionStepsOverride, 10, 50);
        byte[] sourceAudio = musicClient.downloadAudio(song.id());
        if (sourceAudio == null) {
            return CoverResult.fail("no_audio", "网易云原曲不可用（VIP/无版权或接口异常）");
        }
        int startSec = resolveStartSec(song, sourceAudio, startSecOverride, durationSec);
        log.info("点唱提交台式机: songId={}, voice={}, start={}s, duration={}s, steps={}, sourceBytes={}",
                song.id(), voiceId, startSec, durationSec, steps, sourceAudio.length);
        long t0 = System.currentTimeMillis();
        SingServiceClient.SingResponse resp = singClient.sing(new SingServiceClient.SingRequest(
                sourceAudio, "input.mp3", voiceId, startSec, durationSec, steps));
        long elapsed = System.currentTimeMillis() - t0;
        if (!resp.ok()) {
            String code = mapErrorCode(resp);
            log.warn("点唱服务返回失败: songId={}, status={}, error={}, message={}, elapsed={}ms",
                    song.id(), resp.status(), resp.errorCode(), abbreviate(resp.message()), elapsed);
            return new CoverResult(null, voiceId, startSec, durationSec, steps, elapsed, resp.elapsedMs(),
                    code, resp.message());
        }
        log.info("点唱生成完成: songId={}, voice={}, bytes={}, clientElapsed={}ms, serverElapsed={}ms",
                song.id(), voiceId, resp.audio().length, elapsed, resp.elapsedMs());
        return new CoverResult(resp.audio(), voiceId, startSec, durationSec, steps, elapsed, resp.elapsedMs(), null, null);
    }

    /**
     * 起点解析：显式指定直接用（按歌曲时长裁剪）；否则先用本机 ffmpeg 做音频能量扫描选高潮段，
     * 失败再回退按歌词重复段落选副歌，仍失败从 0 开始
     */
    private int resolveStartSec(NetEaseMusicClient.MusicSong song, byte[] sourceAudio,
                                Integer override, int durationSec) {
        int songSeconds = (int) (song.durationMs() / 1000);
        if (override != null) {
            return clampStart(Math.max(0, override), songSeconds, durationSec);
        }
        int climaxStart = AudioClimaxPicker.pickStartSecond(sourceAudio, durationSec);
        if (climaxStart >= 0) {
            int start = clampStart(climaxStart, songSeconds, durationSec);
            log.info("点唱选段(能量高潮): songId={}, start={}s, duration={}s", song.id(), start, durationSec);
            return start;
        }
        String lyric = musicClient.fetchLyric(song.id());
        int chorusStart = LyricChorusPicker.pickStartSecond(lyric, songSeconds, durationSec);
        int start = clampStart(chorusStart, songSeconds, durationSec);
        log.info("点唱选段(歌词副歌兜底): songId={}, start={}s, duration={}s", song.id(), start, durationSec);
        return start;
    }

    private static int clampStart(int start, int songSeconds, int durationSec) {
        if (songSeconds > 0) {
            int maxStart = Math.max(0, songSeconds - durationSec - 1);
            return Math.min(Math.max(0, start), maxStart);
        }
        return Math.max(0, start);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String mapErrorCode(SingServiceClient.SingResponse resp) {
        if (resp.status() == -1) {
            return "unreachable";
        }
        if (resp.status() == 503) {
            return "gpu_busy";
        }
        if (resp.status() == 429) {
            return "busy";
        }
        return resp.errorCode() == null || resp.errorCode().isBlank()
                ? "http_" + resp.status() : resp.errorCode();
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        String oneLine = text.replace('\n', ' ').strip();
        return oneLine.length() <= 120 ? oneLine : oneLine.substring(0, 120) + "...";
    }
}
