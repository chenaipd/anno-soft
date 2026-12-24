package com.annosoft.server.settings.model;

import java.util.List;

/**
 * 配置字段元数据：同时驱动前端表单渲染（类型/选项/范围）与后端保存校验。
 * name 为相对域前缀的 kebab-case 属性名（嵌套用点号，如 bot.pgrep-pattern），
 * 与 yml 键一一对应；restart=true 表示启动期装配/构造期缓存，保存后需重启生效。
 * SECRET 类型读接口只回掩码、保存留空保持原值。
 */
public record FieldMeta(
        String name,
        String label,
        Type type,
        String description,
        List<String> options,
        Double min,
        Double max,
        boolean restart) {

    public enum Type {
        BOOL, INT, LONG, DECIMAL, TEXT, SECRET, ENUM, LIST_TEXT, LIST_LONG
    }

    public FieldMeta {
        if (options == null) {
            options = List.of();
        }
    }

    public static FieldMeta of(String name, String label, Type type, String description) {
        return new FieldMeta(name, label, type, description, List.of(), null, null, false);
    }

    public FieldMeta needsRestart() {
        return new FieldMeta(name, label, type, description, options, min, max, true);
    }

    public FieldMeta range(double min, double max) {
        return new FieldMeta(name, label, type, description, options, min, max, restart);
    }

    public FieldMeta options(String... values) {
        return new FieldMeta(name, label, type, description, List.of(values), min, max, restart);
    }

    public boolean secret() {
        return type == Type.SECRET;
    }
}