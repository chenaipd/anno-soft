package com.annosoft.server.bot.live;

import com.annosoft.common.result.R;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

/**
 * 实时群聊监看接口：活跃群列表 / 群历史时间线 / SSE 实时流（message + decision 事件）。
 */
@RestController
@RequestMapping("/api/bot/live")
@ConditionalOnProperty(prefix = "anno.mybatis", name = "enabled", havingValue = "true")
public class BotLiveController {

    private final BotLiveService liveService;
    private final BotLiveHub liveHub;

    public BotLiveController(BotLiveService liveService, BotLiveHub liveHub) {
        this.liveService = liveService;
        this.liveHub = liveHub;
    }

    @GetMapping("/groups")
    public R<List<BotLiveGroupVO>> groups(@RequestParam(defaultValue = "50") int limit) {
        return R.ok(liveService.recentGroups(limit));
    }

    @GetMapping("/messages")
    public R<List<BotLiveMessageVO>> messages(@RequestParam long chatId,
                                              @RequestParam(defaultValue = "80") int limit) {
        return R.ok(liveService.history(chatId, limit));
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        SseEmitter emitter = new SseEmitter(0L);
        liveHub.subscribe(emitter);
        return emitter;
    }
}
