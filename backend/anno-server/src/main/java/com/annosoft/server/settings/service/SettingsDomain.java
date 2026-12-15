package com.annosoft.server.settings.service;

import com.annosoft.server.settings.model.FieldMeta;

import java.util.List;

/**
 * 配置域 SPI（仿 BotImageGenProvider 的按域扩展风格）：每个可在线配置的功能域提供一个实现，
 * 声明字段元数据（驱动前端表单与后端校验）与取值/热刷新行为。
 * <p>
 * 热生效域（参数每次调用实时读）在各自功能 config 包提供持有器实现本接口，
 * {@link #current()} 返回持有器当前值、{@link #refresh} 原子替换；
 * 重启生效域（启动期装配 Bean/构造期缓存）current() 保持默认 null，
 * 由引擎按 Environment 绑定展示，refresh 空实现——保存只落库，重启后经 EPP 覆盖生效。
 */
public interface SettingsDomain {

    /**
     * 域键（sys_config.config_key，如 bot.group）
     */
    String key();

    String title();

    String description();

    /**
     * yml 前缀（绑定与 DB 覆盖键的公共前缀，如 anno.onebot.group）
     */
    String prefix();

    /**
     * 绑定形状（record 构造器绑定；可与 @ConfigurationProperties 类同一个，也可为自定义形状）
     */
    Class<?> shape();

    List<FieldMeta> fields();

    /**
     * 当前生效值；null = 由引擎按 Environment 绑定（重启生效域）
     */
    default Object current() {
        return null;
    }

    /**
     * 热刷新：merged 为按保存值重建的 shape 实例（重启生效域空实现）
     */
    default void refresh(Object merged) {
    }
}