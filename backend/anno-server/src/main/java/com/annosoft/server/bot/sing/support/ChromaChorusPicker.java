package com.annosoft.server.bot.sing.support;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Mac 本地轻量 Python 色度自相似（Chroma SSM）副歌定位器（优先级 3，无 LRC 兜底）：
 * 通过 {@link ProcessBuilder} 调用 {@code ~/anno-mir-venv/bin/python ~/anno-mir-venv/find_chorus.py}，
 * 10 秒超时保护；环境未部署、退出码非 0 或超时均静默返回空并打警告日志，由上层无感降级到能量扫描。
 */
@Slf4j
@Component
public class ChromaChorusPicker {

    private static final long DEFAULT_TIMEOUT_SECONDS = 10;

    public record Result(double startSec, double totalSec, String method) {
    }

    private final Path pythonBin;
    private final Path scriptPath;
    private final long timeoutSeconds;

    public ChromaChorusPicker() {
        this(defaultVenvDir().resolve("bin/python"),
                defaultVenvDir().resolve("find_chorus.py"),
                DEFAULT_TIMEOUT_SECONDS);
    }

    public ChromaChorusPicker(Path pythonBin, Path scriptPath, long timeoutSeconds) {
        this.pythonBin = pythonBin;
        this.scriptPath = scriptPath;
        this.timeoutSeconds = Math.max(1, timeoutSeconds);
    }

    private static Path defaultVenvDir() {
        String home = System.getProperty("user.home", ".");
        return Path.of(home, "anno-mir-venv");
    }

    public boolean isAvailable() {
        return Files.isExecutable(pythonBin) && Files.isRegularFile(scriptPath);
    }

    /**
     * 对音频字节做 Chroma SSM 副歌定位；脚本不可用/失败/超时返回 empty
     */
    public Optional<Result> detect(byte[] audioBytes, double targetDurationSec) {
        if (audioBytes == null || audioBytes.length == 0 || targetDurationSec <= 0) {
            return Optional.empty();
        }
        if (!isAvailable()) {
            log.warn("Chroma SSM 脚本未就绪（{} / {}），降级到能量扫描", pythonBin, scriptPath);
            return Optional.empty();
        }
        Path tempAudio = null;
        try {
            tempAudio = Files.createTempFile("anno-sing-chroma-", ".audio");
            Files.write(tempAudio, audioBytes);
            return detectFile(tempAudio, targetDurationSec);
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("Chroma SSM 定位异常，降级到能量扫描: {}", e.toString());
            return Optional.empty();
        } finally {
            deleteQuietly(tempAudio);
        }
    }

    /**
     * 对本地已落盘音频文件做 Chroma SSM 副歌定位（需 ASCII 路径以防字符编码问题）
     */
    public Optional<Result> detectFile(Path audioFile, double targetDurationSec) {
        if (audioFile == null || !Files.isRegularFile(audioFile) || targetDurationSec <= 0) {
            return Optional.empty();
        }
        if (!isAvailable()) {
            log.warn("Chroma SSM 脚本未就绪（{} / {}），降级到能量扫描", pythonBin, scriptPath);
            return Optional.empty();
        }
        try {
            ProcessBuilder pb = new ProcessBuilder(
                    pythonBin.toString(),
                    scriptPath.toString(),
                    audioFile.toAbsolutePath().toString(),
                    String.format(Locale.ROOT, "%.2f", targetDurationSec));
            pb.redirectErrorStream(false);
            Path numbaCache = scriptPath.getParent() != null
                    ? scriptPath.getParent().resolve(".numba_cache")
                    : null;
            if (numbaCache != null) {
                pb.environment().put("NUMBA_CACHE_DIR", numbaCache.toString());
            }
            Process proc = pb.start();

            StringBuilder stdout = new StringBuilder();
            Thread reader = Thread.ofVirtual().start(() -> {
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        stdout.append(line).append('\n');
                    }
                } catch (Exception ignored) {
                    // 进程超时被销毁时忽略流关闭异常
                }
            });

            if (!proc.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                proc.destroyForcibly();
                log.warn("Chroma SSM 定位超时({}s)，降级到能量扫描", timeoutSeconds);
                return Optional.empty();
            }
            reader.join(500);

            int rc = proc.exitValue();
            if (rc != 0) {
                String stderr = readQuietly(proc);
                log.warn("Chroma SSM 进程退出码非 0 (rc={})，降级到能量扫描: {}", rc, stderr);
                return Optional.empty();
            }

            return parseJsonOutput(stdout.toString());
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("Chroma SSM 调用异常，降级到能量扫描: {}", e.toString());
            return Optional.empty();
        }
    }

    private Optional<Result> parseJsonOutput(String output) {
        if (output == null || output.isBlank()) {
            log.warn("Chroma SSM 输出为空，降级到能量扫描");
            return Optional.empty();
        }
        String[] lines = output.split("\\R");
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i].trim();
            if (!line.startsWith("{") || !line.endsWith("}")) {
                continue;
            }
            try {
                JSONObject obj = JSONUtil.parseObj(line);
                if (obj.containsKey("error")) {
                    log.warn("Chroma SSM 返回错误: {}", obj.getStr("error"));
                    return Optional.empty();
                }
                Double startSec = obj.getDouble("start_sec");
                Double totalSec = obj.getDouble("total_sec", 0.0);
                String method = obj.getStr("method", "chroma_ssm");
                if (startSec != null && startSec >= 0) {
                    return Optional.of(new Result(startSec, totalSec == null ? 0.0 : totalSec, method));
                }
            } catch (Exception e) {
                log.warn("Chroma SSM JSON 解析失败: line={}, err={}", line, e.getMessage());
            }
        }
        return Optional.empty();
    }

    private static String readQuietly(Process proc) {
        try {
            return new String(proc.getErrorStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static void deleteQuietly(Path path) {
        if (path != null) {
            try {
                Files.deleteIfExists(path);
            } catch (Exception ignored) {
                // 忽略临时文件清理异常
            }
        }
    }
}
