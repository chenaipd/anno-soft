package com.annosoft.server.bot.insights.controller;

import com.annosoft.common.result.R;
import com.annosoft.server.bot.insights.service.BotInsightsService;
import com.annosoft.server.bot.insights.vo.BotInsightsVO;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 群聊数据洞察只读接口
 */
@RestController
@RequestMapping("/api/bot/insights")
@ConditionalOnProperty(prefix = "anno.mybatis", name = "enabled", havingValue = "true")
public class BotInsightsController {

    private final BotInsightsService insightsService;

    public BotInsightsController(BotInsightsService insightsService) {
        this.insightsService = insightsService;
    }

    @GetMapping("/overview")
    public R<BotInsightsVO> overview(@RequestParam(required = false) Long groupId,
                                     @RequestParam(defaultValue = "30") int days) {
        return R.ok(insightsService.overview(groupId, days));
    }
}
