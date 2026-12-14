package com.annosoft.server.bot.persona.service;

import com.annosoft.server.bot.persona.persistence.BotAiPresetEntity;
import com.annosoft.server.bot.persona.persistence.BotAiPresetMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * AI 系统预设加载器（bot_ai_preset 表）：每次 AI 调用前实时查库——限流 10 次/分钟 +
 * 本地 MySQL 亚毫秒查询，开销可忽略；换来改库立即生效、无需重启。
 * 查库异常 / 无启用记录 / 提示词为空时回退调用方传入的内置默认，DB 故障时 bot 退回默认人设不失声。
 */
@Slf4j
@Component
public class BotAiPresetLoader {

    private final BotAiPresetMapper mapper;
    private final String presetKey;

    public BotAiPresetLoader(BotAiPresetMapper mapper,
                             @Value("${anno.onebot.chat-preset-key:qq_bot}") String presetKey) {
        this.mapper = mapper;
        this.presetKey = presetKey;
    }

    @PostConstruct
    void logStartup() {
        log.info("AI 预设加载器就绪: presetKey={}, 数据源 bot_ai_preset（每次调用实时查库，改库立即生效）", presetKey);
    }

    /**
     * @param defaultPrompt 内置默认提示词（查不到/异常时的兜底）
     * @return 生效的系统提示词
     */
    public String loadSystemPrompt(String defaultPrompt) {
        return loadSystemPrompt(presetKey, defaultPrompt);
    }

    /**
     * 按 key 查预设（重载）：群聊按群档案覆盖人格时使用
     *
     * @param presetKey     bot_ai_preset.preset_key
     * @param defaultPrompt 内置默认提示词（查不到/异常时的兜底）
     * @return 生效的系统提示词
     */
    public String loadSystemPrompt(String presetKey, String defaultPrompt) {
        try {
            BotAiPresetEntity entity = mapper.selectOne(new LambdaQueryWrapper<BotAiPresetEntity>()
                    .eq(BotAiPresetEntity::getPresetKey, presetKey)
                    .eq(BotAiPresetEntity::getEnabled, 1));
            if (entity != null && !entity.getSystemPrompt().isBlank()) {
                return entity.getSystemPrompt();
            }
            log.warn("AI 预设未配置或已停用: presetKey={}, 本次使用内置默认", presetKey);
        } catch (Exception e) {
            log.error("AI 预设加载失败: presetKey={}, 本次使用内置默认", presetKey, e);
        }
        return defaultPrompt;
    }
}
