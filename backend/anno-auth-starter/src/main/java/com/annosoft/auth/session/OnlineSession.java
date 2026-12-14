package com.annosoft.auth.session;

/**
 * 在线会话信息（record：不可变值对象）
 *
 * @param jti       会话唯一 ID（对应 JWT 的 jti），踢单条会话用
 * @param loginTime 登录时间（epoch 毫秒）
 */
public record OnlineSession(Long userId, String username, String jti, long loginTime) {
}
