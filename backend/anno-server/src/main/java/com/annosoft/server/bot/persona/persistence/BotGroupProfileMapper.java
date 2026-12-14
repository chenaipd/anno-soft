package com.annosoft.server.bot.persona.persistence;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** bot_group_profile 表访问：只读（档案由使用方直接改库维护，应用不写） */
@Mapper
public interface BotGroupProfileMapper extends BaseMapper<BotGroupProfileEntity> {
}
