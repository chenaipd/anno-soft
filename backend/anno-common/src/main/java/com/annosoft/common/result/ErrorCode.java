package com.annosoft.common.result;

import lombok.Getter;

/**
 * 全局错误码
 */
@Getter
public enum ErrorCode {

    SUCCESS(0, "成功"),

    BAD_REQUEST(400, "请求参数错误"),
    UNAUTHORIZED(401, "未登录或登录已过期"),
    FORBIDDEN(403, "无访问权限"),
    NOT_FOUND(404, "资源不存在"),

    USERNAME_OR_PASSWORD_ERROR(1001, "用户名或密码错误"),
    TOKEN_INVALID(1002, "令牌无效"),

    SYSTEM_ERROR(500, "系统内部错误");

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }

}
