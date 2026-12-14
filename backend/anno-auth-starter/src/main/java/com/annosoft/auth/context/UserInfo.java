package com.annosoft.auth.context;

/**
 * 当前登录用户信息（record：不可变值对象）
 */
public record UserInfo(Long userId, String username) {
}
