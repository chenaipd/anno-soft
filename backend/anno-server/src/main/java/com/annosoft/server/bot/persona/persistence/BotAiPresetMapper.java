package com.annosoft.server.bot.persona.persistence;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** bot_ai_preset 表访问：只读（预设由使用方直接改库维护，应用不写） */
@Mapper
public interface BotAiPresetMapper extends BaseMapper<BotAiPresetEntity> {
}
