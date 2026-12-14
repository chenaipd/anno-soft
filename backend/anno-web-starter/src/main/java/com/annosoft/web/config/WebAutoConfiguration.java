package com.annosoft.web.config;

import com.annosoft.web.handler.GlobalExceptionHandler;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/**
 * Web 模块自动配置，开关：anno.web.enabled（默认开启）
 */
@AutoConfiguration
@ConditionalOnProperty(prefix = "anno.web", name = "enabled", havingValue = "true", matchIfMissing = true)
public class WebAutoConfiguration {

    @Bean
    public GlobalExceptionHandler globalExceptionHandler() {
        return new GlobalExceptionHandler();
    }
}
