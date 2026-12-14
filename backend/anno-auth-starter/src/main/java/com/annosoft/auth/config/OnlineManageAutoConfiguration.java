package com.annosoft.auth.config;

import com.annosoft.auth.session.RedisTokenSessionService;
import com.annosoft.auth.session.TokenSessionService;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 在线会话管理自动配置，开关：anno.auth.online-manage（默认关闭）。
 * 开启需同时具备：可用的 Redis（StringRedisTemplate）——由 spring.data.redis 配置驱动。
 */
@AutoConfiguration
@ConditionalOnProperty(prefix = "anno.auth", name = "online-manage", havingValue = "true")
public class OnlineManageAutoConfiguration {

    @Bean
    @ConditionalOnBean(StringRedisTemplate.class)
    public TokenSessionService tokenSessionService(StringRedisTemplate stringRedisTemplate,
                                                   AnnoAuthProperties properties) {
        return new RedisTokenSessionService(stringRedisTemplate, properties.sessionKeyPrefix());
    }
}
