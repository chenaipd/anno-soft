package com.annosoft.server.bot.record.controller;

import com.annosoft.common.result.R;
import com.annosoft.server.bot.record.service.BotOpsService;
import com.annosoft.server.bot.record.vo.BotMessageLogVO;
import com.annosoft.server.bot.record.vo.BotMetricsVO;
import com.annosoft.server.bot.record.vo.PageVO;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/**
 * 机器人运营统计与消息审计接口（纯只读：不提供修改/删除日志接口）。
 */
@RestController
@RequestMapping("/api/bot")
@ConditionalOnProperty(prefix = "anno.mybatis", name = "enabled", havingValue = "true")
public class BotOpsController {

    private final BotOpsService botOpsService;

    public BotOpsController(BotOpsService botOpsService) {
        this.botOpsService = botOpsService;
    }

    @GetMapping("/metrics")
    public R<BotMetricsVO> metrics(@RequestParam(defaultValue = "30") int days) {
        return R.ok(botOpsService.getMetrics(days));
    }

    @GetMapping("/messages")
    public R<PageVO<BotMessageLogVO>> messages(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sessionType,
            @RequestParam(required = false) String direction,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Boolean hasImageDesc,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startTime,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endTime,
            @RequestParam(defaultValue = "true") boolean masked) {
        return R.ok(botOpsService.pageMessages(
                page, size, sessionType, direction, status, keyword, hasImageDesc, startTime, endTime, masked));
    }
}
