package com.annosoft.server.settings.vo;

import java.util.List;

/**
 * 配置中心 schema：全部域 + 字段元数据 + 默认值/当前保存值（密钥掩码）。
 * value = DB 覆盖合并后的值（表单初值）；pendingRestart = 有重启生效项与当前运行值不一致。
 */
public record SettingsSchemaVO(List<Domain> domains) {

    public record Domain(String key, String title, String description,
                         boolean pendingRestart, List<Field> fields) {
    }

    public record Field(String name, String label, String type, String description,
                        List<String> options, Double min, Double max,
                        boolean restart, boolean secret, Object defaultValue, Object value) {
    }
}