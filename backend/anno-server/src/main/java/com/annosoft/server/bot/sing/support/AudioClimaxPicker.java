package com.annosoft.server.bot.sing.support;

import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 高潮段选取（音频能量扫描）：用本机 ffmpeg 把整首歌解码为 8kHz 单声道 PCM，
 * 按秒统计能量，在截取时长窗口内找能量总和最大的起点——流行歌能量峰值通常落在副歌/高潮段。
 * 纯本地计算不依赖台式机；找不到 ffmpeg 或解码失败返回 -1，由调用方回退歌词副歌识别。
 */
@Slf4j
public final class AudioClimaxPicker {

    private static final int SAMPLE_RATE = 8000;
    private static final int DECODE_TIMEOUT_SECONDS = 20;
    private static final int MIN_PCM_BYTES = SAMPLE_RATE * 2; // 至少 1 秒
    private static final int MAX_PCM_BYTES = 64 * 1024 * 1024; // 约 68 分钟 8k 单声道 16bit

    private AudioClimaxPicker() {
    }

    /**
     * 扫描整首歌能量选高潮段起点（秒）；音频为空/ffmpeg 不可用/解码失败返回 -1
     *
     * @param audioBytes    整首歌音频字节（mp3/wav/flac/m4a 等 ffmpeg 可解码格式）
     * @param windowSeconds 截取窗口时长（秒）
     */
    public static int pickStartSecond(byte[] audioBytes, int windowSeconds) {
        if (audioBytes == null || audioBytes.length == 0 || windowSeconds <= 0) {
            return -1;
        }
        String ffmpeg = resolveFfmpeg();
        if (ffmpeg == null) {
            log.debug("未找到 ffmpeg，跳过能量选段");
            return -1;
        }
        Path input = null;
        Path pcm = null;
        try {
            input = Files.createTempFile("anno-sing-climax-", ".audio");
            pcm = Files.createTempFile("anno-sing-climax-", ".pcm");
            Files.write(input, audioBytes);
            Process proc = new ProcessBuilder(ffmpeg, "-v", "error", "-y",
                    "-i", input.toString(), "-vn", "-ac", "1", "-ar", String.valueOf(SAMPLE_RATE),
                    "-f", "s16le", pcm.toString())
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            if (!proc.waitFor(DECODE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                proc.destroyForcibly();
                log.warn("能量选段解码超时({}s)，回退歌词副歌", DECODE_TIMEOUT_SECONDS);
                return -1;
            }
            if (proc.exitValue() != 0) {
                log.debug("能量选段解码失败(rc={})，回退歌词副歌", proc.exitValue());
                return -1;
            }
            long size = Files.size(pcm);
            if (size < MIN_PCM_BYTES || size > MAX_PCM_BYTES) {
                log.debug("能量选段 PCM 大小异常({} bytes)，回退歌词副歌", size);
                return -1;
            }
            byte[] bytes = Files.readAllBytes(pcm);
            return pickBestStartFromPcm(bytes, SAMPLE_RATE, windowSeconds);
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.debug("能量选段异常，回退歌词副歌: {}", e.toString());
            return -1;
        } finally {
            deleteQuietly(input);
            deleteQuietly(pcm);
        }
    }

    /**
     * 从 s16le 小端 PCM 里按秒能量滑窗找最大能量窗口起点（纯函数，便于单测）。
     * 时长不足一个窗口返回 0；无效输入返回 -1。
     */
    static int pickBestStartFromPcm(byte[] pcm, int sampleRate, int windowSeconds) {
        if (pcm == null || sampleRate <= 0 || windowSeconds <= 0) {
            return -1;
        }
        int totalSeconds = (pcm.length / 2) / sampleRate;
        if (totalSeconds <= 0) {
            return -1;
        }
        if (totalSeconds <= windowSeconds) {
            return 0;
        }
        long[] energy = new long[totalSeconds];
        int idx = 0;
        for (int sec = 0; sec < totalSeconds; sec++) {
            long sum = 0;
            for (int i = 0; i < sampleRate; i++) {
                int lo = pcm[idx] & 0xFF;
                int sample = (short) ((pcm[idx + 1] << 8) | lo);
                sum += (long) sample * sample;
                idx += 2;
            }
            energy[sec] = sum;
        }
        long windowSum = 0;
        for (int i = 0; i < windowSeconds; i++) {
            windowSum += energy[i];
        }
        long bestSum = windowSum;
        int bestStart = 0;
        for (int start = 1; start + windowSeconds <= totalSeconds; start++) {
            windowSum += energy[start + windowSeconds - 1] - energy[start - 1];
            if (windowSum > bestSum) {
                bestSum = windowSum;
                bestStart = start;
            }
        }
        return bestStart;
    }

    private static String resolveFfmpeg() {
        String env = System.getenv("FFMPEG_PATH");
        if (env != null && !env.isBlank() && Files.isExecutable(Path.of(env.strip()))) {
            return env.strip();
        }
        List<String> candidates = new ArrayList<>();
        String pathEnv = System.getenv("PATH");
        if (pathEnv != null) {
            for (String dir : pathEnv.split(File.pathSeparator)) {
                if (!dir.isBlank()) {
                    candidates.add(dir + File.separator + "ffmpeg");
                }
            }
        }
        candidates.add("/opt/homebrew/bin/ffmpeg");
        candidates.add("/usr/local/bin/ffmpeg");
        for (String candidate : candidates) {
            Path path = Path.of(candidate);
            if (Files.isExecutable(path) && !Files.isDirectory(path)) {
                return path.toString();
            }
        }
        return null;
    }

    private static void deleteQuietly(Path path) {
        if (path != null) {
            try {
                Files.deleteIfExists(path);
            } catch (Exception ignored) {
                // 临时文件清理失败忽略
            }
        }
    }
}
