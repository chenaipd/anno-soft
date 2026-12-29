package com.annosoft.server.bot.sing.client;

import cn.hutool.http.Header;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.annosoft.server.bot.sing.config.BotSingSettings;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 局域网台式机歌声服务客户端（Windows FastAPI，端口 9881）：
 * <ul>
 *   <li>GET /health 免 token：探测可达性 / busy / 空闲显存（短超时，失败返回 null 由上层降级）；</li>
 *   <li>POST /sing multipart 同步调用：audio 原曲 + voice_id + start_sec/duration_sec/diffusion_steps，
 *       成功响应即 audio/mpeg 字节；busy(429)/gpu_busy(503)/job_failed(500) 等统一错误体
 *       {"error","message"} 解析成 {@link SingResponse}（不抛异常，由上层决定降级）；</li>
 *   <li>base-url / token / timeout 每次调用实时读配置（配置中心热生效）。</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "anno.sing", name = "enabled", havingValue = "true")
public class SingServiceClient {

    private static final int CONNECT_TIMEOUT_MS = 5_000;
    private static final int HEALTH_CONNECT_TIMEOUT_MS = 1_500;
    private static final int HEALTH_READ_TIMEOUT_MS = 2_500;

    private final BotSingSettings settings;

    public SingServiceClient(BotSingSettings settings) {
        this.settings = settings;
    }

    /**
     * 健康检查摘要（freeVramMb/voices 取不到为空）
     */
    public record Health(boolean busy, Integer freeVramMb, String gpu, List<String> voices) {
    }

    /**
     * 点唱请求：audio 为原曲文件字节（mp3/wav/flac/m4a），filename 带扩展名，startSec 支持小数秒（用于句首吸附）
     */
    public record SingRequest(byte[] audio, String filename, String voiceId,
                              double startSec, int durationSec, int diffusionSteps) {
    }

    /**
     * 点唱响应：ok() 时 audio 为翻唱 mp3 字节；失败时 errorCode/message 来自服务端统一错误体
     * （status=-1 表示网络不可达/超时，errorCode=unreachable）
     */
    public record SingResponse(int status, byte[] audio, String errorCode, String message, long elapsedMs) {

        public boolean ok() {
            return status == 200 && audio != null && audio.length > 0;
        }
    }

    /**
     * 是否已配置服务地址（空白 = 未就绪，不向 AI 宣告点唱能力）
     */
    public boolean isConfigured() {
        return baseUrlOrEmpty(settings.current().baseUrl()).length() > 0;
    }

    /**
     * 健康探测（短超时）：不可达/解析失败返回 null
     */
    public Health health() {
        String baseUrl = baseUrlOrEmpty(settings.current().baseUrl());
        if (baseUrl.isEmpty()) {
            return null;
        }
        try (HttpResponse resp = HttpUtil.createGet(baseUrl + "/health")
                .setConnectionTimeout(HEALTH_CONNECT_TIMEOUT_MS)
                .setReadTimeout(HEALTH_READ_TIMEOUT_MS)
                .execute()) {
            if (!resp.isOk()) {
                log.warn("点唱服务健康检查返回非 200: status={}, body={}", resp.getStatus(), abbreviate(resp.body()));
                return null;
            }
            JSONObject obj = JSONUtil.parseObj(resp.body());
            Integer freeVram = obj.getInt("free_vram_mb");
            List<String> voices = new ArrayList<>();
            JSONArray arr = obj.getJSONArray("voices");
            if (arr != null) {
                for (Object item : arr) {
                    if (item != null && !item.toString().isBlank()) {
                        voices.add(item.toString());
                    }
                }
            }
            return new Health(Boolean.TRUE.equals(obj.getBool("busy")), freeVram, obj.getStr("gpu"), voices);
        } catch (Exception e) {
            log.debug("点唱服务健康检查失败: baseUrl={}, err={}", baseUrl, e.toString());
            return null;
        }
    }

    /**
     * 提交点唱任务（同步等待台式机推理返回，读超时取配置 timeout-millis）。
     * 不抛异常：网络异常归一为 status=-1 / errorCode=unreachable
     */
    public SingResponse sing(SingRequest req) {
        String baseUrl = baseUrlOrEmpty(settings.current().baseUrl());
        if (baseUrl.isEmpty()) {
            return new SingResponse(-1, null, "not_configured", "anno.sing.base-url 未配置", -1);
        }
        long t0 = System.currentTimeMillis();
        try {
            HttpRequest request = HttpRequest.post(baseUrl + "/sing")
                    .setConnectionTimeout(CONNECT_TIMEOUT_MS)
                    .setReadTimeout(Math.max(10_000, settings.current().timeoutMillis()))
                    .form("audio", req.audio(), req.filename())
                    .form("voice_id", req.voiceId())
                    .form("start_sec", formatStartSec(req.startSec()))
                    .form("duration_sec", String.valueOf(req.durationSec()))
                    .form("diffusion_steps", String.valueOf(req.diffusionSteps()));
            String token = settings.current().token();
            if (token != null && !token.isBlank()) {
                request.header("X-Sing-Token", token.strip());
            }
            try (HttpResponse resp = request.execute()) {
                int status = resp.getStatus();
                byte[] body = resp.bodyBytes();
                String contentType = resp.header(Header.CONTENT_TYPE);
                if (status == 200 && contentType != null && contentType.startsWith("audio")
                        && body != null && body.length > 0) {
                    return new SingResponse(status, body, null, null, parseServerElapsed(resp));
                }
                return parseError(status, body);
            }
        } catch (Exception e) {
            long elapsed = System.currentTimeMillis() - t0;
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("点唱服务调用异常: baseUrl={}, elapsed={}ms, err={}", baseUrl, elapsed, e.toString());
            return new SingResponse(-1, null, "unreachable", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), elapsed);
        }
    }

    private static SingResponse parseError(int status, byte[] body) {
        String errorCode = "http_" + status;
        String message = "";
        if (body != null && body.length > 0) {
            String text = new String(body, StandardCharsets.UTF_8);
            try {
                JSONObject obj = JSONUtil.parseObj(text);
                errorCode = obj.getStr("error", errorCode);
                message = obj.getStr("message", "");
            } catch (Exception ignored) {
                message = abbreviate(text);
            }
        }
        return new SingResponse(status, null, errorCode, message, -1);
    }

    private static long parseServerElapsed(HttpResponse resp) {
        try {
            String header = resp.header("X-Elapsed-Ms");
            return header == null ? -1 : Long.parseLong(header.strip());
        } catch (Exception e) {
            return -1;
        }
    }

    private static String formatStartSec(double startSec) {
        double safe = Math.max(0.0, Math.round(startSec * 100.0) / 100.0);
        if (safe == Math.rint(safe)) {
            return String.valueOf((long) safe);
        }
        String formatted = String.format(Locale.ROOT, "%.2f", safe);
        return formatted.endsWith("0") ? formatted.substring(0, formatted.length() - 1) : formatted;
    }

    private static String baseUrlOrEmpty(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return "";
        }
        String trimmed = baseUrl.strip();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        String oneLine = text.replace('\n', ' ').strip();
        return oneLine.length() <= 120 ? oneLine : oneLine.substring(0, 120) + "...";
    }
}
