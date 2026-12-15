package com.annosoft.server.bot.persona.controller;

import com.annosoft.common.result.R;
import com.annosoft.server.bot.persona.service.BotPresetManageService;
import com.annosoft.server.bot.persona.vo.PresetSaveRequest;
import com.annosoft.server.bot.persona.vo.PresetVO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 人格预设管理接口（前端人格管理页）：bot_ai_preset CRUD，改完即时生效
 */
@RestController
@RequestMapping("/api/bot/presets")
public class BotPresetController {

    private final BotPresetManageService presetManageService;

    public BotPresetController(BotPresetManageService presetManageService) {
        this.presetManageService = presetManageService;
    }

    @GetMapping
    public R<List<PresetVO>> list() {
        return R.ok(presetManageService.list());
    }

    @PostMapping
    public R<PresetVO> create(@RequestBody PresetSaveRequest request) {
        return R.ok(presetManageService.create(request));
    }

    @PutMapping("/{id}")
    public R<PresetVO> update(@PathVariable long id, @RequestBody PresetSaveRequest request) {
        return R.ok(presetManageService.update(id, request));
    }

    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable long id) {
        presetManageService.delete(id);
        return R.ok();
    }
}