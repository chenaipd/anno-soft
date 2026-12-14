package com.annosoft.server.bot.record.persistence;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** bot_message_log 表访问：仅 insert（消息日志只写不改） */
@Mapper
public interface BotMessageLogMapper extends BaseMapper<BotMessageLogEntity> {
}
