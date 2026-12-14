package com.annosoft.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * 认证模块配置项，前缀 anno.auth。
 * record 构造器绑定（SB 完整支持）：不可变、无 setter；
 * String/List 组件必须用 @DefaultValue 声明缺省值（否则绑定为 null），
 * boolean/long 等原始类型天然有缺省值（false/0），无需注解。
 *
 * @param enabled         是否启用登录拦截（默认关闭：项目初期接口无需认证；有用户体系后再开启）
 * @param onlineManage    是否开启在线会话管理（需 Redis）
 * @param slidingRenewal  滑动续期：每次请求刷新会话 TTL（需 online-manage 开启）
 * @param sessionKeyPrefix 会话记录在 Redis 中的 key 前缀
 * @param secret          JWT 签名密钥（生产环境务必在配置中覆盖）
 * @param expireSeconds   token 有效期（秒），默认 24 小时
 * @param header          请求头名称
 * @param excludeUrls     无需登录即可访问的路径（Ant 风格）
 */
@ConfigurationProperties(prefix = "anno.auth")
public record AnnoAuthProperties(
        boolean enabled,
        boolean onlineManage,
        boolean slidingRenewal,
        @DefaultValue("anno:auth:online:") String sessionKeyPrefix,
        @DefaultValue("annosoft-dev-secret-key-please-change-in-production-0123456789") String secret,
        @DefaultValue("86400") long expireSeconds,
        @DefaultValue("Authorization") String header,
        @DefaultValue({"/api/auth/login", "/health", "/actuator/**", "/error"}) List<String> excludeUrls) {

    /**
     * 紧凑构造器：防御性拷贝，保证列表不可变
     */
    public AnnoAuthProperties {
        excludeUrls = List.copyOf(excludeUrls);
    }
}
