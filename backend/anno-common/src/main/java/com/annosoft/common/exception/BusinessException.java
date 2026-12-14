package com.annosoft.common.exception;

import com.annosoft.common.result.ErrorCode;
import lombok.Getter;

import java.io.Serial;

/**
 * 业务异常，由全局异常处理器统一转换为 R 响应
 */
@Getter
public class BusinessException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final int code;

    public BusinessException(ErrorCode errorCode) {
        super(errorCode.getMessage());
        this.code = errorCode.getCode();
    }

    public BusinessException(ErrorCode errorCode, String message) {
        super(message);
        this.code = errorCode.getCode();
    }

    public BusinessException(int code, String message) {
        super(message);
        this.code = code;
    }

}
