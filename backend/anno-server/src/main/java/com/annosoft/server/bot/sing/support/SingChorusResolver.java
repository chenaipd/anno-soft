package com.annosoft.server.bot.sing.support;

import com.annosoft.server.bot.music.client.NetEaseMusicClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * 副歌起点 4 级级联定位器 + 统一 LRC 句首吸附 + 本地缓存：
 * <ol start="0">
 *   <li>本地缓存命中（{@code manual} 直接返回不吸附；其余返回已吸附的 {@code finalStartSec}）；</li>
 *   <li>曲库原生高潮接口（1.5s 短超时 + 合法性校验；长曲 &lt; 10% 时与 LRC 交叉验证）；</li>
 *   <li>纯 Java LRC 重复歌词段定位（{@link LrcChorusDetector}）；</li>
 *   <li>Mac 本地轻量 Python 色度自相似 Chroma SSM（{@link ChromaChorusPicker}）；</li>
 *   <li>兜底：保留现有 ffmpeg 能量扫描（{@link AudioClimaxPicker}），失败退到总时长 30%（短曲 0s）。</li>
 * </ol>
 * 只要本曲有 LRC，对步骤 1~4 得到的粗略起点统一做 ±3.5s 句首吸附并提前 0.35s，写缓存后返回。
 */
@Slf4j
@Component
public class SingChorusResolver {

    public record Resolution(double startSec, String source, boolean cacheHit, long elapsedMs) {
    }

    private final NetEaseMusicClient musicClient;
    private final ChorusLocationCache cache;
    private final ChromaChorusPicker chromaPicker;

    public SingChorusResolver(NetEaseMusicClient musicClient, ChorusLocationCache cache,
                              ChromaChorusPicker chromaPicker) {
        this.musicClient = musicClient;
        this.cache = cache;
        this.chromaPicker = chromaPicker;
    }

    /**
     * 解析副歌起点秒数（支持线上网易云歌曲与本地上传音频）
     */
    public Resolution resolve(NetEaseMusicClient.MusicSong song, byte[] sourceAudio, double targetDurationSec) {
        long t0 = System.nanoTime();
        boolean online = song != null && song.id() > 0;
        String cacheKey = online
                ? ChorusLocationCache.onlineKey("netease", song.id())
                : ChorusLocationCache.localKey(sourceAudio);
        double totalDurationSec = song != null && song.durationMs() > 0 ? song.durationMs() / 1000.0 : 0.0;

        // 0) 本地缓存优先
        Optional<ChorusLocationCache.Entry> cached = cache.get(cacheKey);
        if (cached.isPresent()) {
            ChorusLocationCache.Entry entry = cached.get();
            double start = entry.isManual()
                    ? round2(Math.max(0.0, entry.startSec()))
                    : clampStart(entry.startSec(), totalDurationSec, targetDurationSec);
            long ms = elapsedMillis(t0);
            log.info("点唱副歌缓存命中: key={}, source={}, start={}s, elapsed={}ms",
                    cacheKey, entry.source(), start, ms);
            return new Resolution(start, entry.source(), true, ms);
        }

        // 获取并清洗 LRC（步骤 1 交叉验证、步骤 2 定位、步骤 5 句首吸附均复用）
        List<LrcChorusDetector.LyricLine> lyricLines = List.of();
        if (online) {
            String rawLrc = musicClient.fetchLyric(song.id());
            lyricLines = LrcChorusDetector.parseLrc(rawLrc);
        }

        Double rawStart = null;
        String source = null;

        // 1) 线上曲库原生高潮接口（1.5s 超时）
        if (online) {
            OptionalDouble platformOpt = musicClient.fetchChorusStartSeconds(song.id());
            if (platformOpt.isPresent()) {
                double platformStart = platformOpt.getAsDouble();
                if (isPlatformStartValid(platformStart, totalDurationSec, targetDurationSec)) {
                    if (totalDurationSec > 120.0 && platformStart < totalDurationSec * 0.10 && !lyricLines.isEmpty()) {
                        OptionalDouble lrcCross = LrcChorusDetector.detectChorusStart(
                                lyricLines, totalDurationSec, targetDurationSec);
                        if (lrcCross.isPresent()) {
                            rawStart = lrcCross.getAsDouble();
                            source = ChorusLocationCache.SOURCE_LRC;
                            log.info("平台高潮起点偏早({}s < 10%)，LRC 交叉验证改用 {}s: key={}",
                                    round2(platformStart), round2(rawStart), cacheKey);
                        } else {
                            rawStart = platformStart;
                            source = ChorusLocationCache.SOURCE_PLATFORM;
                        }
                    } else {
                        rawStart = platformStart;
                        source = ChorusLocationCache.SOURCE_PLATFORM;
                    }
                } else {
                    log.debug("平台高潮起点未通过合法性校验({}s, total={}s)，降级 LRC: key={}",
                            platformStart, totalDurationSec, cacheKey);
                }
            }
        }

        // 2) 纯 Java LRC 重复歌词段定位
        if (rawStart == null && !lyricLines.isEmpty()) {
            OptionalDouble lrcOpt = LrcChorusDetector.detectChorusStart(
                    lyricLines, totalDurationSec, targetDurationSec);
            if (lrcOpt.isPresent()) {
                rawStart = lrcOpt.getAsDouble();
                source = ChorusLocationCache.SOURCE_LRC;
            }
        }

        // 3) Mac 本地轻量 Python 色度自相似（Chroma SSM）
        if (rawStart == null && sourceAudio != null && sourceAudio.length > 0) {
            Optional<ChromaChorusPicker.Result> chromaOpt = chromaPicker.detect(sourceAudio, targetDurationSec);
            if (chromaOpt.isPresent()) {
                ChromaChorusPicker.Result r = chromaOpt.get();
                rawStart = r.startSec();
                if (totalDurationSec <= 0 && r.totalSec() > 0) {
                    totalDurationSec = r.totalSec();
                }
                source = ChorusLocationCache.SOURCE_CHROMA;
            }
        }

        // 4) 兜底：现有 ffmpeg 能量扫描，仍失败退至总时长 30%（短曲退 0）
        if (rawStart == null) {
            int climaxStart = AudioClimaxPicker.pickStartSecond(sourceAudio, Math.max(1, (int) Math.round(targetDurationSec)));
            if (climaxStart >= 0) {
                rawStart = (double) climaxStart;
            } else if (totalDurationSec > targetDurationSec + 5.0) {
                rawStart = totalDurationSec * 0.30;
            } else {
                rawStart = 0.0;
            }
            source = ChorusLocationCache.SOURCE_FALLBACK;
        }

        // 5) 统一 LRC 句首吸附（±3.5s 吸附 + 提前 0.35s 留吸气口）
        double snapped = lyricLines.isEmpty()
                ? round2(Math.max(0.0, rawStart))
                : LrcChorusDetector.snapToLyricStart(rawStart, lyricLines);
        double finalStart = clampStart(snapped, totalDurationSec, targetDurationSec);

        cache.putAuto(cacheKey, finalStart, source);
        long ms = elapsedMillis(t0);
        log.info("点唱副歌定位完成: key={}, source={}, raw={}s, final={}s, hasLrc={}, elapsed={}ms",
                cacheKey, source, round2(rawStart), finalStart, !lyricLines.isEmpty(), ms);
        return new Resolution(finalStart, source, false, ms);
    }

    static boolean isPlatformStartValid(double rawStart, double totalDurationSec, double targetDurationSec) {
        if (Double.isNaN(rawStart) || Double.isInfinite(rawStart) || rawStart < 0.0) {
            return false;
        }
        if (totalDurationSec <= 0.0) {
            return true;
        }
        double maxAllowed = totalDurationSec - Math.max(15.0, targetDurationSec * 0.6);
        return rawStart <= maxAllowed;
    }

    static double clampStart(double startSec, double totalDurationSec, double targetDurationSec) {
        double safe = Math.max(0.0, startSec);
        if (totalDurationSec > 0.0) {
            double maxStart = Math.max(0.0, totalDurationSec - targetDurationSec - 0.5);
            safe = Math.min(safe, maxStart);
        }
        return round2(safe);
    }

    private static long elapsedMillis(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
