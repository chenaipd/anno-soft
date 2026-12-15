package com.annosoft.server.settings.config;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.logging.DeferredLogFactory;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.apache.commons.logging.Log;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;

/**
 * 启动期 DB 配置覆盖：yml 加载后、Bean 绑定前，用纯 JDBC 读 sys_config 铺成最高优先级
 * PropertySource——所有 @ConfigurationProperties（含各 starter 与 spring.ai.*）重启后
 * 都按 DB 值装配，starter 无需感知配置中心。运行期热刷新另走 SettingsDomain 持有器。
 * <p>
 * fail-soft：mybatis 关闭 / 数据源未配 / DB 不可达 / 表不存在一律 warn 跳过，
 * 应用按 yml 正常启动（配置中心不可用不阻断 bot 主链路，与项目降级约定一致）。
 * 此时 DataSource Bean 尚未装配，只能 DriverManager 直连（登录/查询各 3s 超时防卡启动）。
 */
public class SysConfigEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    public static final String SOURCE_NAME = "annoSysConfig";

    private static final ObjectMapper JSON = new ObjectMapper();

    private final Log log;

    public SysConfigEnvironmentPostProcessor(DeferredLogFactory logFactory) {
        this.log = logFactory.getLog(getClass());
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!Boolean.parseBoolean(environment.getProperty("anno.mybatis.enabled"))) {
            return;
        }
        String url = environment.getProperty("spring.datasource.url");
        if (url == null || url.isBlank()) {
            return;
        }
        try {
            Map<String, Object> overrides = loadOverrides(url,
                    environment.getProperty("spring.datasource.username", ""),
                    environment.getProperty("spring.datasource.password", ""));
            if (overrides.isEmpty()) {
                return;
            }
            environment.getPropertySources().addFirst(new MapPropertySource(SOURCE_NAME, overrides));
            log.info("sys_config 启动覆盖已加载: " + overrides.size() + " 项");
        } catch (Exception e) {
            log.warn("sys_config 读取失败（表不存在或 DB 不可达），按 yml 启动: " + e.getMessage());
        }
    }

    private Map<String, Object> loadOverrides(String url, String username, String password) throws Exception {
        DriverManager.setLoginTimeout(3);
        Map<String, Object> overrides = new HashMap<>();
        try (Connection conn = DriverManager.getConnection(url, username, password);
             Statement stmt = conn.createStatement()) {
            stmt.setQueryTimeout(3);
            try (ResultSet rs = stmt.executeQuery("SELECT config_key, config_value FROM sys_config")) {
                while (rs.next()) {
                    Map<String, String> entries = JSON.readValue(rs.getString("config_value"),
                            new TypeReference<Map<String, String>>() {
                            });
                    overrides.putAll(entries);
                }
            }
        }
        return overrides;
    }

    @Override
    public int getOrder() {
        // 必须在 application.yml 加载完成之后（mybatis 排除 EPP 之后，避免重复读已排除的数据源场景）
        return ConfigDataEnvironmentPostProcessor.ORDER + 150;
    }
}