package com.annosoft.web.handler;

import com.annosoft.common.exception.BusinessException;
import com.annosoft.common.result.ErrorCode;
import com.annosoft.common.result.R;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Optional;

/**
 * 全局异常处理：所有异常统一转换为 R 返回体。
 * <p>
 * 用「单 handler + switch 模式匹配」替代多个 @ExceptionHandler 方法：
 * 分发逻辑集中在一处，case 顺序即匹配顺序——
 * {@link MethodArgumentNotValidException} 是 {@link BindException} 的子类，
 * 子类 case 必须写在父类之前，否则永远轮不到它（这是模式匹配 switch 的核心语义）。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(Exception.class)
    public R<Void> handle(Exception e) {
        return switch (e) {
            case BusinessException be -> {
                log.warn("业务异常: code={}, message={}", be.getCode(), be.getMessage());
                yield R.fail(be.getCode(), be.getMessage());
            }
            case MethodArgumentNotValidException ve -> R.fail(ErrorCode.BAD_REQUEST.getCode(), extractFieldMessage(ve));
            case BindException be -> R.fail(ErrorCode.BAD_REQUEST.getCode(), extractFieldMessage(be));
            case NoResourceFoundException nf -> R.fail(ErrorCode.NOT_FOUND);
            default -> {
                log.error("系统异常", e);
                yield R.fail(ErrorCode.SYSTEM_ERROR);
            }
        };
    }

    private String extractFieldMessage(BindException e) {
        return Optional.ofNullable(e.getBindingResult().getFieldError())
                .map(fe -> fe.getField() + " " + fe.getDefaultMessage())
                .orElse(ErrorCode.BAD_REQUEST.getMessage());
    }
}
