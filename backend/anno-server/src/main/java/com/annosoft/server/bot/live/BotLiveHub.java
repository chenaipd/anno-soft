package com.annosoft.server.bot.live;

import com.annosoft.server.bot.trace.BotDecisionTrace;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 实时总线（SSE 扇出）：把新落库的 bot 消息与决策追踪推给管理端长连接。
 * 单实例内存扇出（个人项目单后端进程足够）；连接断开/超时自动摘除，15 秒心跳防代理超时断连。
 * 事件名：message（BotLiveMessageVO）/ decision（BotDecisionTrace）。
 */
@Slf4j
@Component
public class BotLiveHub {

    private static final int MAX_EMITTERS = 20;

    private final CopyOnWriteArrayList<SseEmitter> emitters = new CopyOnWriteArrayList<>();

    public void subscribe(SseEmitter emitter) {
        if (emitters.size() >= MAX_EMITTERS) {
            try {
                emitter.send(SseEmitter.event().comment("too many connections"));
            } catch (Exception ignored) {
                // 对端已断开
            }
            emitter.complete();
            return;
        }
        emitters.add(emitter);
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> {
            emitters.remove(emitter);
            emitter.complete();
        });
        emitter.onError(e -> emitters.remove(emitter));
        try {
            emitter.send(SseEmitter.event().name("hello").data("connected", MediaType.TEXT_PLAIN));
        } catch (Exception e) {
            emitters.remove(emitter);
        }
    }

    public void publishMessage(BotLiveMessageVO message) {
        broadcast("message", message);
    }

    public void publishDecision(BotDecisionTrace trace) {
        broadcast("decision", trace);
    }

    private void broadcast(String eventName, Object payload) {
        for (SseEmitter emitter : emitters) {
            send(emitter, eventName, payload);
        }
    }

    private void send(SseEmitter emitter, String eventName, Object payload) {
        try {
            synchronized (emitter) {
                emitter.send(SseEmitter.event().name(eventName).data(payload, MediaType.APPLICATION_JSON));
            }
        } catch (Exception e) {
            // 对端已断开（页面关闭/刷新）：只摘除并正常收尾，不走 completeWithError，
            // 否则会派发一次异步错误到全局异常处理，控制台刷断开栈
            emitters.remove(emitter);
            try {
                emitter.complete();
            } catch (Exception ignored) {
                // 已结束或容器已回收
            }
        }
    }

    @Scheduled(fixedDelay = 15_000)
    public void heartbeat() {
        for (SseEmitter emitter : emitters) {
            try {
                synchronized (emitter) {
                    emitter.send(SseEmitter.event().comment("ping"));
                }
            } catch (Exception e) {
                emitters.remove(emitter);
                try {
                    emitter.complete();
                } catch (Exception ignored) {
                    // 已结束或容器已回收
                }
            }
        }
    }
}
