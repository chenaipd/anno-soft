package com.annosoft.server.bot.guard;

import com.annosoft.common.result.R;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 自保雷达只读接口：配额 / 限流 / 节流全量快照
 */
@RestController
@RequestMapping("/api/bot/guards")
public class BotGuardController {

    private final BotGuardService guardService;

    public BotGuardController(BotGuardService guardService) {
        this.guardService = guardService;
    }

    @GetMapping("/overview")
    public R<BotGuardOverviewVO> overview() {
        return R.ok(guardService.overview());
    }
}
