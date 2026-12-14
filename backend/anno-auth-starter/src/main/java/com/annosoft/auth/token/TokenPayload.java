package com.annosoft.auth.token;

import com.annosoft.auth.context.UserInfo;

/**
 * token 解析结果：用户信息 + 会话唯一 ID（jti）
 */
public record TokenPayload(UserInfo user, String jti) {
}
