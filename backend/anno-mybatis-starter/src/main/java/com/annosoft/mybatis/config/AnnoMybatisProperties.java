package com.annosoft.mybatis.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * MyBatis 模块配置项，前缀 anno.mybatis（record 构造器绑定）
 *
 * @param enabled 是否启用本模块自动配置（默认关闭，开启后需提供 spring.datasource 数据源配置）
 */
@ConfigurationProperties(prefix = "anno.mybatis")
public record AnnoMybatisProperties(boolean enabled) {
}
