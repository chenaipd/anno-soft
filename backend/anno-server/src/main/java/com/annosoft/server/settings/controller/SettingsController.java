package com.annosoft.server.settings.controller;

import com.annosoft.common.result.R;
import com.annosoft.server.settings.service.SysConfigService;
import com.annosoft.server.settings.vo.SettingsSaveRequest;
import com.annosoft.server.settings.vo.SettingsSaveVO;
import com.annosoft.server.settings.vo.SettingsSchemaVO;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 功能配置中心接口（前端功能配置页）：schema 驱动表单，按域保存/重置。
 * 热生效域保存即生效；重启生效域保存落库、重启后经 EPP 覆盖装配。
 */
@RestController
@RequestMapping("/api/settings")
@ConditionalOnProperty(prefix = "anno.mybatis", name = "enabled", havingValue = "true")
public class SettingsController {

    private final SysConfigService sysConfigService;

    public SettingsController(SysConfigService sysConfigService) {
        this.sysConfigService = sysConfigService;
    }

    @GetMapping("/schema")
    public R<SettingsSchemaVO> schema() {
        return R.ok(sysConfigService.schema());
    }

    @PutMapping("/{domain}")
    public R<SettingsSaveVO> save(@PathVariable String domain, @RequestBody SettingsSaveRequest request) {
        return R.ok(sysConfigService.save(domain, request.values()));
    }

    /**
     * 重置域：删 DB 覆盖行回到 yml 默认（热域立即生效，重启域重启后生效）
     */
    @PostMapping("/{domain}/reset")
    public R<SettingsSaveVO> reset(@PathVariable String domain) {
        return R.ok(sysConfigService.reset(domain));
    }
}