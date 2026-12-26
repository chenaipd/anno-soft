package com.annosoft.server.bot.trace;

import com.annosoft.common.result.R;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 决策追踪只读接口：最近 N 条漏斗决策记录（已含实时 SSE 推送在 /api/bot/live/stream）。
 */
@RestController
@RequestMapping("/api/bot/decisions")
public class BotDecisionController {

    private final BotDecisionTraceRecorder recorder;

    public BotDecisionController(BotDecisionTraceRecorder recorder) {
        this.recorder = recorder;
    }

    @GetMapping
    public R<List<BotDecisionTrace>> recent(@RequestParam(defaultValue = "200") int limit,
                                            @RequestParam(required = false) Long groupId,
                                            @RequestParam(required = false) String outcome,
                                            @RequestParam(required = false) String source) {
        return R.ok(recorder.recent(limit, groupId, outcome, source));
    }
}
