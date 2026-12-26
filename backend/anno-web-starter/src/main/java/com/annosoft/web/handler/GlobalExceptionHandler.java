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
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Optional;

/**
 * 全局异常处理：业务异常统一转换为 R 返回体。
 * <p>
 * 用「单 handler + switch 模式匹配」集中分发：
 * case 顺序即匹配顺序——{@link MethodArgumentNotValidException} 是 {@link BindException}
 * 的子类，子类 case 必须写在父类之前，否则永远轮不到它（这是模式匹配 switch 的核心语义）。
 * <p>
 * 唯一独立的 handler 是 {@link AsyncRequestNotUsableException}（SSE 客户端断开）：
 * 响应已不可写，不能返回 R，也不能按系统异常打 ERROR 栈，静默记 debug 即可。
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

    /**
     * SSE 长连接（实时群聊 / 决策追踪）在浏览器刷新、关闭页面或跳转时客户端直接断开，
     * Spring 会把容器错误通知派发到这里。这是正常生命周期事件，只打 debug 静默处理；
     * 若落到兜底 handler 会打 ERROR 栈，并在 text/event-stream 响应上尝试写 R 再报一条转换失败警告。
     */
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public void handleClientDisconnected(AsyncRequestNotUsableException e) {
        log.debug("客户端已断开连接: {}", e.getMessage());
    }

    private String extractFieldMessage(BindException e) {
        return Optional.ofNullable(e.getBindingResult().getFieldError())
                .map(fe -> fe.getField() + " " + fe.getDefaultMessage())
                .orElse(ErrorCode.BAD_REQUEST.getMessage());
    }
}
