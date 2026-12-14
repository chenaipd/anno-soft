package com.annosoft.mybatis.config;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;

import java.util.HashMap;
import java.util.Map;

/**
 * 当 anno.mybatis.enabled 未开启时，排除数据源 / MyBatis-Plus 相关自动配置，
 * 使"仅引入本模块但暂不使用"的应用无需配置数据源也能正常启动。
 */
public class MybatisDisabledEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    private static final String[] EXCLUDED_AUTO_CONFIGURATIONS = {
            // Spring Boot 数据源相关
            "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
            "org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration",
            "org.springframework.boot.sql.init.autoconfigure.SqlInitializationAutoConfiguration",
            // MyBatis-Plus 相关
            "com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration",
            "com.baomidou.mybatisplus.autoconfigure.MybatisPlusInnerInterceptorAutoConfiguration",
            "com.baomidou.mybatisplus.autoconfigure.MybatisPlusLanguageDriverAutoConfiguration",
            "com.baomidou.mybatisplus.autoconfigure.IdentifierGeneratorAutoConfiguration",
            "com.baomidou.mybatisplus.autoconfigure.DdlAutoConfiguration"
    };

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String enabled = environment.getProperty("anno.mybatis.enabled");
        if (Boolean.parseBoolean(enabled)) {
            return;
        }
        String exclude = String.join(",", EXCLUDED_AUTO_CONFIGURATIONS);
        // 追加应用自身已配置的排除项，避免覆盖
        String existing = environment.getProperty("spring.autoconfigure.exclude");
        if (existing != null && !existing.isBlank()) {
            exclude = exclude + "," + existing;
        }
        Map<String, Object> source = new HashMap<>();
        source.put("spring.autoconfigure.exclude", exclude);
        environment.getPropertySources()
                .addFirst(new MapPropertySource("annoMybatisExcludes", source));
    }

    @Override
    public int getOrder() {
        // 必须在配置文件（application.yml）加载完成之后执行，才能读到 anno.mybatis.enabled
        return ConfigDataEnvironmentPostProcessor.ORDER + 100;
    }
}
