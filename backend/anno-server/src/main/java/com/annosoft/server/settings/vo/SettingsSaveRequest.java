package com.annosoft.server.settings.vo;

import java.util.Map;

/**
 * 保存配置域请求：values 为字段名 → 值（表单全量提交；密钥留空 = 保持原值）。
 * 字段集由 schema 动态决定，故用 Map 承载，外层仍是明确的 Request 对象。
 */
public record SettingsSaveRequest(Map<String, Object> values) {
}