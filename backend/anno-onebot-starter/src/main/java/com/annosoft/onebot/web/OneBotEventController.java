package com.annosoft.onebot.web;

import com.annosoft.onebot.config.OneBotProperties;
import com.annosoft.onebot.event.OneBotEvent;
import com.annosoft.onebot.event.OneBotEventParser;
import com.annosoft.onebot.handler.OneBotHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ExecutorService;

/**
 * OneBot 11 事件上报接收端（协议端配置 HTTP POST 到 /onebot/event）。
 * <p>
 * 协议要点（前两条为抓包实证，NapCat 4.18.42；LLBot 1.3.x 同款）：
 * <ul>
 *   <li>鉴权：NapCat / LLBot 的 HTTP 上报【不携带】Authorization/access_token，而是 GitHub webhook 式的
 *       HMAC-SHA1 请求体签名——请求头 {@code x-signature: sha1=<hex>}，密钥即配置的 token；
 *       Bearer/query 形式保留作兜底（标准 OneBot 11 实现 / 手工 curl 自测）。
 *       比对全程 {@link MessageDigest#isEqual} 常量时间，避免逐字节短路的时序侧信道；</li>
 *   <li>应答：NapCat 会把响应体当 JSON 解析以提取"快速操作"（如回复），200 + 空体会让它
 *       每条消息记一次 JSON 解析错误——固定回 {@code {}}（无快速操作）保持双方日志干净；
 *       LLBot 对 200 + {@code {}} 也会走一轮快速操作解析（无害但多余），配置
 *       {@code anno.onebot.report-reply=no-content} 改回 204 空体即跳过；</li>
 *   <li>handler 在独立虚拟线程上异步执行、本方法立即返回：AI 调用动辄数秒，同步处理会耗尽
 *       协议端上报超时导致其判定失败（还可能重试，造成重复消费）。</li>
 * </ul>
 */
@Slf4j
@RestController
public class OneBotEventController {

    private final OneBotProperties properties;
    private final List<OneBotHandler> handlers;
    private final ExecutorService executor;

    public OneBotEventController(OneBotProperties properties,
                                 ObjectProvider<OneBotHandler> handlerProvider,
                                 ExecutorService executor) {
        this.properties = properties;
        this.handlers = handlerProvider.orderedStream().toList();
        this.executor = executor;
    }

    /**
     * body 用 byte[] 接：HMAC 必须对原始字节计算，String 往返编码可能引入偏差
     */
    @PostMapping("/onebot/event")
    public ResponseEntity<String> onEvent(@RequestBody byte[] body,
                                          @RequestHeader(value = "X-Signature", required = false) String signature,
                                          @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
                                          @RequestParam(value = "access_token", required = false) String accessTokenParam) {
        if (!properties.reportToken().isBlank() && !tokenMatched(signature, body, authorization, accessTokenParam)) {
            log.warn("OneBot 事件上报 token 校验失败");
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        OneBotEvent event = OneBotEventParser.parse(new String(body, StandardCharsets.UTF_8));
        if (event instanceof OneBotEvent.Other other) {
            log.debug("OneBot 事件(未结构化): postType={}, body={}", other.postType(), abbreviate(other.rawJson()));
        }
        executor.submit(() -> handlers.forEach(handler -> safeAccept(handler, event)));
        if ("no-content".equalsIgnoreCase(properties.reportReply())) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body("{}");
    }

    private boolean tokenMatched(String signature, byte[] body, String authorization, String accessTokenParam) {
        if (signature != null && !signature.isBlank()) {
            String hex = hmacSha1Hex(properties.reportToken(), body);
            String given = signature.trim();
            // 同时接受 "sha1=<hex>" 与裸 hex 两种写法
            return MessageDigest.isEqual(("sha1=" + hex).getBytes(StandardCharsets.UTF_8), given.getBytes(StandardCharsets.UTF_8))
                    || MessageDigest.isEqual(hex.getBytes(StandardCharsets.UTF_8), given.getBytes(StandardCharsets.UTF_8));
        }
        String given = authorization != null && authorization.startsWith("Bearer ")
                ? authorization.substring(7).trim()
                : accessTokenParam;
        if (given == null) {
            return false;
        }
        return MessageDigest.isEqual(
                properties.reportToken().getBytes(StandardCharsets.UTF_8),
                given.getBytes(StandardCharsets.UTF_8));
    }

    private static String hmacSha1Hex(String secret, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
            return HexFormat.of().formatHex(mac.doFinal(body));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HmacSHA1 不可用（JDK 必备算法）", e);
        }
    }

    /**
     * 单个 handler 的异常兜底：不让一个业务处理器拖垮事件分发
     */
    private void safeAccept(OneBotHandler handler, OneBotEvent event) {
        try {
            switch (event) {
                case OneBotEvent.PrivateMessage m -> handler.onPrivateMessage(m);
                case OneBotEvent.GroupMessage m -> handler.onGroupMessage(m);
                case OneBotEvent.Other m -> handler.onOtherEvent(m);
            }
        } catch (Exception e) {
            log.error("OneBot 事件处理异常: handler={}", handler.getClass().getSimpleName(), e);
        }
    }

    private static String abbreviate(String text) {
        return text.length() <= 200 ? text : text.substring(0, 200) + "...";
    }
}
