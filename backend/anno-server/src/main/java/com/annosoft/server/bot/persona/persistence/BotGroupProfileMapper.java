package com.annosoft.server.bot.persona.persistence;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** bot_group_profile 表访问：AI 调用实时读，管理接口（BotGroupProfileController）写 */
@Mapper
public interface BotGroupProfileMapper extends BaseMapper<BotGroupProfileEntity> {
}
