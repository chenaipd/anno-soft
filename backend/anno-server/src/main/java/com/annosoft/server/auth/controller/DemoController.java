package com.annosoft.server.auth.controller;

import com.annosoft.auth.context.UserContext;
import com.annosoft.common.result.R;
import com.annosoft.server.auth.vo.HelloVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 演示受保护接口：从 UserContext 获取当前登录用户
 */
@RestController
@RequestMapping("/api/demo")
public class DemoController {

    @GetMapping("/hello")
    public R<HelloVO> hello() {
        // anno.auth.enabled=false 时拦截器不填充 UserContext（get 为 null），
        // 演示接口兜底 guest，避免页面出现 "hello, null"
        String username = Optional.ofNullable(UserContext.getUsername()).orElse("guest");
        Long userId = Optional.ofNullable(UserContext.getUserId()).orElse(0L);
        return R.ok(new HelloVO(
                "hello, " + username,
                userId,
                LocalDateTime.now().toString()));
    }
}
