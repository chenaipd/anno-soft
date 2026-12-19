package com.annosoft.server.bot.record.controller;

import com.annosoft.common.result.R;
import com.annosoft.server.bot.record.service.RedisGuardsService;
import com.annosoft.server.bot.record.vo.RedisGuardsVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Redis 自保配额水位只读监控接口
 */
@RestController
@RequestMapping("/api/bot")
public class BotMonitorController {

    private final RedisGuardsService redisGuardsService;

    public BotMonitorController(RedisGuardsService redisGuardsService) {
        this.redisGuardsService = redisGuardsService;
    }

    @GetMapping("/redis-guards")
    public R<RedisGuardsVO> redisGuards() {
        return R.ok(redisGuardsService.inspect());
    }
}
