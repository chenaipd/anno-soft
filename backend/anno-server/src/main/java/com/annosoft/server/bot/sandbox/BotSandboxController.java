package com.annosoft.server.bot.sandbox;

import com.annosoft.common.result.R;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Bot 沙箱接口：预填真实群上下文 / 模拟一条群消息（只算不发，不写状态）
 */
@RestController
@RequestMapping("/api/bot/sandbox")
@ConditionalOnProperty(prefix = "anno.onebot", name = "enabled", havingValue = "true")
public class BotSandboxController {

    private final BotSandboxService sandboxService;

    public BotSandboxController(BotSandboxService sandboxService) {
        this.sandboxService = sandboxService;
    }

    @GetMapping("/prefill")
    public R<BotSandboxPrefillVO> prefill(@RequestParam(required = false) Long groupId) {
        return R.ok(sandboxService.prefill(groupId));
    }

    @PostMapping("/simulate")
    public R<BotSandboxResultVO> simulate(@RequestBody BotSandboxRequest request) {
        return R.ok(sandboxService.simulate(request));
    }
}
