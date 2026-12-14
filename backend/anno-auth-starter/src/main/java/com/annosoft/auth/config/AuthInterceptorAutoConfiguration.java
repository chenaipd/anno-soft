package com.annosoft.auth.config;

import com.annosoft.auth.interceptor.AuthInterceptor;
import com.annosoft.auth.session.TokenSessionService;
import com.annosoft.auth.util.JwtUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 登录拦截自动配置，开关：anno.auth.enabled（默认关闭——项目初期接口无需认证，
 * 有用户体系后再开启；未来接入 Spring Security OAuth2 时可整体停用本模块）
 */
@Slf4j
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "anno.auth", name = "enabled", havingValue = "true")
public class AuthInterceptorAutoConfiguration {

    @Bean
    public WebMvcConfigurer authWebMvcConfigurer(JwtUtil jwtUtil, AnnoAuthProperties properties,
                                                 ObjectProvider<TokenSessionService> sessionServiceProvider) {
        log.info("anno-auth 登录拦截已启用, 拦截除 {} 之外的所有请求", properties.excludeUrls());
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(new AuthInterceptor(jwtUtil, properties, sessionServiceProvider.getIfAvailable()))
                        .addPathPatterns("/**")
                        .excludePathPatterns(properties.excludeUrls());
            }
        };
    }
}
