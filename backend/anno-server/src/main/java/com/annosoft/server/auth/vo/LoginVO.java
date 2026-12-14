package com.annosoft.server.auth.vo;

/**
 * 登录结果返回（record：不可变值对象，组件名即 JSON 字段名）
 */
public record LoginVO(String token, String username) {
}
