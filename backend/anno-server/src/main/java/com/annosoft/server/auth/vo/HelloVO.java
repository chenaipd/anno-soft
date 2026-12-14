package com.annosoft.server.auth.vo;

/**
 * 演示接口返回（record：不可变值对象，组件名即 JSON 字段名）
 */
public record HelloVO(String message, Long userId, String time) {
}
