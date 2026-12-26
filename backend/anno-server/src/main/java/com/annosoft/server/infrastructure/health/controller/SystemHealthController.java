package com.annosoft.server.infrastructure.health.controller;

import com.annosoft.common.result.R;
import com.annosoft.server.infrastructure.health.service.SystemHealthService;
import com.annosoft.server.infrastructure.health.vo.SystemHealthVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 系统健康总览接口：组件状态、协议端 QQ 登录态与扫码二维码、自动拉起配置
 */
@RestController
@RequestMapping("/api/system")
public class SystemHealthController {

    private final SystemHealthService healthService;

    public SystemHealthController(SystemHealthService healthService) {
        this.healthService = healthService;
    }

    @GetMapping("/overview")
    public R<SystemHealthVO> overview() {
        return R.ok(healthService.overview());
    }
}
