package com.annosoft.redis.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Redis 模块配置项，前缀 anno.redis（record 构造器绑定）
 *
 * @param enabled   是否启用本模块自动配置（默认关闭，开启后需提供 spring.data.redis 连接配置）
 * @param keyPrefix key 前缀，可为空
 */
@ConfigurationProperties(prefix = "anno.redis")
public record AnnoRedisProperties(
        boolean enabled,
        @DefaultValue("") String keyPrefix) {
}
