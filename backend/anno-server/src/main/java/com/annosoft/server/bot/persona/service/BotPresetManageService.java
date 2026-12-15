package com.annosoft.server.bot.persona.service;

import com.annosoft.common.exception.BusinessException;
import com.annosoft.common.result.ErrorCode;
import com.annosoft.server.bot.persona.persistence.BotAiPresetEntity;
import com.annosoft.server.bot.persona.persistence.BotAiPresetMapper;
import com.annosoft.server.bot.persona.vo.PresetSaveRequest;
import com.annosoft.server.bot.persona.vo.PresetVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 人格预设管理（前端人格管理页）：CRUD bot_ai_preset，应用每次 AI 调用实时查库，改完即时生效。
 */
@Service
public class BotPresetManageService {

    private final BotAiPresetMapper mapper;

    public BotPresetManageService(BotAiPresetMapper mapper) {
        this.mapper = mapper;
    }

    public List<PresetVO> list() {
        return mapper.selectList(new LambdaQueryWrapper<BotAiPresetEntity>()
                        .orderByAsc(BotAiPresetEntity::getPresetKey)).stream()
                .map(BotPresetManageService::toVO)
                .toList();
    }

    public PresetVO create(PresetSaveRequest request) {
        validate(request);
        if (keyExists(request.presetKey(), null)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "预设键已存在: " + request.presetKey());
        }
        BotAiPresetEntity entity = new BotAiPresetEntity();
        apply(entity, request);
        mapper.insert(entity);
        return toVO(entity);
    }

    public PresetVO update(long id, PresetSaveRequest request) {
        validate(request);
        BotAiPresetEntity entity = mapper.selectById(id);
        if (entity == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "预设不存在: " + id);
        }
        if (keyExists(request.presetKey(), id)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "预设键已存在: " + request.presetKey());
        }
        apply(entity, request);
        mapper.updateById(entity);
        return toVO(entity);
    }

    public void delete(long id) {
        mapper.deleteById(id);
    }

    private boolean keyExists(String presetKey, Long excludeId) {
        return mapper.selectCount(new LambdaQueryWrapper<BotAiPresetEntity>()
                .eq(BotAiPresetEntity::getPresetKey, presetKey)
                .ne(excludeId != null, BotAiPresetEntity::getId, excludeId)) > 0;
    }

    private static void validate(PresetSaveRequest request) {
        if (request.presetKey() == null || request.presetKey().isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "预设键不能为空");
        }
        if (request.name() == null || request.name().isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "预设名不能为空");
        }
        if (request.systemPrompt() == null || request.systemPrompt().isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "系统提示词不能为空");
        }
    }

    private static void apply(BotAiPresetEntity entity, PresetSaveRequest request) {
        entity.setPresetKey(request.presetKey().strip());
        entity.setName(request.name().strip());
        entity.setSystemPrompt(request.systemPrompt());
        entity.setEnabled(request.enabled() == null || request.enabled() ? 1 : 0);
    }

    private static PresetVO toVO(BotAiPresetEntity entity) {
        return new PresetVO(entity.getId(), entity.getPresetKey(), entity.getName(), entity.getSystemPrompt(),
                entity.getEnabled() != null && entity.getEnabled() == 1, entity.getUpdateTime());
    }
}