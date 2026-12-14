package com.annosoft.server.infrastructure.health.vo;

/**
 * 健康检查返回（record：不可变值对象，组件名即 JSON 字段名）
 */
public record HealthVO(String status, String app, String time) {
}
