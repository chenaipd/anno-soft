package com.annosoft.server.bot.voice.client;

import com.annosoft.server.bot.voice.config.BotVoiceSettings;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import com.annosoft.server.bot.voice.service.BotTtsProvider;

/**
 * Edge TTS 提供方（anno.voice.provider=edge 时装配，中文免费 TTS 主路径）：微软 Edge 浏览器
 * 「大声朗读」同款接口，零成本无 key、中文神经音色质量好，输出 mp3（24kHz/48kbps，体积只有
 * wav 的 1/8）。协议要点（对齐社区库 edge-tts）：
 * <ul>
 *   <li>WSS 握手带 DRM 令牌 Sec-MS-GEC = SHA256(Windows 文件时间 ticks + TrustedClientToken)，
 *       ticks 对齐 5 分钟窗口——令牌按本机时钟生成，本机钟差超窗口必 403，故握手被拒时读服务端
 *       Date 头校时钟偏差重试一次（社区库同款自愈）；</li>
 *   <li>连接后发 speech.config（声明 mp3 输出）与 SSML 两条文本帧，收二进制帧（2 字节大端头长 +
 *       头 + 负载，只取 Path:audio）拼音频，收到 Path:turn.end 文本帧即完整；</li>
 *   <li>已知风险：2026-10 起旧端点对部分 IP/地区出现 403（社区在迁移 v2 端点
 *       api.msedgeservices.com，其 GEC 算法已变）——本实现跟随 v1 + 时钟自愈，若整体失效需跟进
 *       社区库迁移。</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "anno.voice", name = "enabled", havingValue = "true")
public class EdgeTtsClient implements BotTtsProvider {

    private static final String TRUSTED_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4";

    private static final String WSS_URL =
            "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1?TrustedClientToken=" + TRUSTED_TOKEN;

    /** DRM 算法版本（"1-" 系 GEC 算法 + Edge 版本号，社区库 edge-tts 钉的值） */
    private static final String DRM_VERSION = "1-130.0.2849.68";

    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/130.0.0.0 Safari/537.36 Edg/130.0.0.0";

    /** Edge 朗读扩展的 Origin（服务端按此识别客户端来源） */
    private static final String ORIGIN = "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold";

    /** Windows 文件时间纪元偏移（1601-01-01 → 1970-01-01，秒） */
    private static final long WIN_EPOCH_SECONDS = 11_644_473_600L;

    /** X-Timestamp 格式（python edge-tts 的 date_to_string 同款，必须英文 locale） */
    private static final DateTimeFormatter TIMESTAMP_FMT = DateTimeFormatter
            .ofPattern("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.ENGLISH);

    private final BotVoiceSettings settings;
    private final HttpClient client;

    /** 本机与服务端的时钟偏差（毫秒，403 自愈时校正；GEC 令牌按校正后时间生成） */
    private volatile long clockSkewMillis;

    public EdgeTtsClient(BotVoiceSettings settings) {
        this.settings = settings;
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    /** SSML xml:lang：从音色名解析 locale（zh-CN-XiaoyiNeural → zh-CN），音色决定语言；每次合成解析（热改音色即时跟随） */
    private String ssmlLang() {
        String[] parts = settings.current().edgeVoice().split("-");
        return parts.length >= 2 ? parts[0] + "-" + parts[1] : "zh-CN";
    }

    @Override
    public String name() {
        return "edge";
    }

    /** 单次尝试的结果：audio 非空即成功；handshakeRejected=true 表示握手 403（时钟偏差已校正，可重试） */
    private record Attempt(byte[] audio, boolean handshakeRejected) {
    }

    @Override
    public byte[] synthesize(String text, String lang, String emotion) {
        // emotion 仅 gptsovits 有意义（参考音频决定情绪）；edge 的语言/音色由音色名绑定，忽略
        Attempt attempt = synthesizeOnce(text);
        if (attempt.audio() != null) {
            return attempt.audio();
        }
        if (attempt.handshakeRejected()) {
            attempt = synthesizeOnce(text); // 令牌已按校正后的时钟重算
        }
        return attempt.audio();
    }

    private Attempt synthesizeOnce(String text) {
        CompletableFuture<byte[]> done = new CompletableFuture<>();
        ByteArrayOutputStream audio = new ByteArrayOutputStream();
        StringBuilder textFrame = new StringBuilder();
        WebSocket.Listener listener = new WebSocket.Listener() {
            @Override
            public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                textFrame.append(data);
                if (last) {
                    if (textFrame.indexOf("Path:turn.end") >= 0) {
                        done.complete(audio.toByteArray());
                    }
                    textFrame.setLength(0);
                }
                ws.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onBinary(WebSocket ws, ByteBuffer data, boolean last) {
                byte[] payload = audioPayload(data);
                if (payload != null) {
                    audio.writeBytes(payload);
                }
                ws.request(1);
                return null;
            }

            @Override
            public void onError(WebSocket ws, Throwable error) {
                done.completeExceptionally(error);
            }
        };
        WebSocket ws = null;
        try {
            ws = connect(listener);
            ws.sendText(speechConfig(), true).join();
            ws.sendText(ssmlRequest(text), true).join();
            byte[] bytes = done.get(settings.current().timeoutMillis(), TimeUnit.MILLISECONDS);
            if (bytes == null || bytes.length == 0) {
                log.warn("Edge TTS 合成无音频返回: chars={}", text.length());
                return new Attempt(null, false);
            }
            return new Attempt(bytes, false);
        } catch (Exception e) {
            if (unwrapHandshake(e) != null) {
                WebSocketHandshakeException hse = unwrapHandshake(e);
                if (hse.getResponse().statusCode() == 403) {
                    correctClockSkew(hse);
                    return new Attempt(null, true);
                }
                log.warn("Edge TTS 握手失败: status={}", hse.getResponse().statusCode());
                return new Attempt(null, false);
            }
            log.warn("Edge TTS 合成失败: {}", e.toString());
            return new Attempt(null, false);
        } finally {
            if (ws != null) {
                ws.abort(); // 完成或失败都断开（短连接，一条语音一次会话）
            }
        }
    }

    private WebSocket connect(WebSocket.Listener listener) throws Exception {
        String url = WSS_URL + "&ConnectionId=" + UUID.randomUUID().toString().replace("-", "")
                + "&Sec-MS-GEC=" + secMsGec() + "&Sec-MS-GEC-Version=" + DRM_VERSION;
        return client.newWebSocketBuilder()
                .header("Origin", ORIGIN)
                .header("User-Agent", USER_AGENT)
                .buildAsync(URI.create(url), listener)
                .get(settings.current().timeoutMillis(), TimeUnit.MILLISECONDS);
    }

    /**
     * GEC 令牌：当前时间（校正钟差后）→ Windows 文件时间 ticks（100ns）→ 向下对齐 5 分钟 →
     * SHA256(ticks + TrustedClientToken) 大写十六进制
     */
    private String secMsGec() {
        long seconds = (System.currentTimeMillis() + clockSkewMillis) / 1000 + WIN_EPOCH_SECONDS;
        seconds -= seconds % 300;
        seconds *= 10_000_000L;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((seconds + TRUSTED_TOKEN).getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(digest).toUpperCase(Locale.ROOT);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    /** 握手 403 多为本机钟差超 GEC 5 分钟窗口：按响应 Date 头校偏差（社区库 handle_client_response_error 同款） */
    private void correctClockSkew(WebSocketHandshakeException e) {
        try {
            String date = e.getResponse().headers().firstValue("date").orElse(null);
            if (date == null) {
                return;
            }
            long serverMs = OffsetDateTime.parse(date, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli();
            clockSkewMillis = serverMs - System.currentTimeMillis();
            log.info("Edge TTS 时钟偏差校正: skewMillis={}", clockSkewMillis);
        } catch (Exception ex) {
            log.warn("服务端 Date 头解析失败，跳过时钟校正", ex);
        }
    }

    /** speech.config：声明输出格式 mp3（24kHz/48kbps/单声道），不要边界元数据（省流量） */
    private static String speechConfig() {
        return "X-Timestamp:" + timestamp() + "\r\n"
                + "Content-Type:application/json; charset=utf-8\r\n"
                + "Path:speech.config\r\n\r\n"
                + "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{"
                + "\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"false\"},"
                + "\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}";
    }

    /** SSML 请求：voice 走 anno.voice.edge-voice，语速由 speed-factor 折算成 prosody rate 百分比 */
    private String ssmlRequest(String text) {
        String escaped = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        long ratePct = Math.round((settings.current().speedFactor() - 1.0) * 100);
        String rate = (ratePct >= 0 ? "+" : "") + ratePct + "%";
        return "X-RequestId:" + UUID.randomUUID().toString().replace("-", "") + "\r\n"
                + "Content-Type:application/ssml+xml\r\n"
                + "X-Timestamp:" + timestamp() + "\r\n"
                + "Path:ssml\r\n\r\n"
                + "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='" + ssmlLang() + "'>"
                + "<voice name='" + settings.current().edgeVoice() + "'>"
                + "<prosody pitch='+0Hz' rate='" + rate + "' volume='+0%'>" + escaped + "</prosody>"
                + "</voice></speak>";
    }

    /**
     * 二进制帧 = 2 字节大端头长 + 头区（含 Path:audio 等）+ 负载；只取音频负载，其余帧（元数据）丢弃
     */
    private static byte[] audioPayload(ByteBuffer frame) {
        if (frame.remaining() < 2) {
            return null;
        }
        int headerLen = ((frame.get() & 0xFF) << 8) | (frame.get() & 0xFF);
        if (frame.remaining() < headerLen) {
            return null;
        }
        byte[] headers = new byte[headerLen];
        frame.get(headers);
        if (!new String(headers, StandardCharsets.US_ASCII).contains("Path:audio")) {
            return null;
        }
        byte[] payload = new byte[frame.remaining()];
        frame.get(payload);
        return payload;
    }

    private static String timestamp() {
        return TIMESTAMP_FMT.format(OffsetDateTime.now(ZoneOffset.UTC));
    }

    private static WebSocketHandshakeException unwrapHandshake(Throwable e) {
        Throwable cur = e;
        while (cur != null) {
            if (cur instanceof WebSocketHandshakeException hse) {
                return hse;
            }
            cur = cur.getCause();
        }
        return null;
    }
}
