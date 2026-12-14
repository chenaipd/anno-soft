package com.annosoft.auth.config;

import com.annosoft.auth.util.JwtUtil;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * JWT 工具自动配置：始终可用（登录签发 token 不受登录拦截开关影响）
 */
@AutoConfiguration
@EnableConfigurationProperties(AnnoAuthProperties.class)
public class JwtAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public JwtUtil jwtUtil(AnnoAuthProperties properties) {
        return new JwtUtil(properties.secret(), properties.expireSeconds());
    }
}
