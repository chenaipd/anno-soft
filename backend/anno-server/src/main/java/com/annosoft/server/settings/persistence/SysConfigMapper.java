package com.annosoft.server.settings.persistence;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** sys_config 表访问：配置中心读写 */
@Mapper
public interface SysConfigMapper extends BaseMapper<SysConfigEntity> {
}