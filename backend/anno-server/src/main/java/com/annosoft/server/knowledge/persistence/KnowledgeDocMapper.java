package com.annosoft.server.knowledge.persistence;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 知识库文档登记 Mapper：通用 CRUD 足够，无自写语句
 */
@Mapper
public interface KnowledgeDocMapper extends BaseMapper<KnowledgeDocEntity> {
}