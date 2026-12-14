package com.annosoft.server.auth.controller;

import com.annosoft.auth.config.AnnoAuthProperties;
import com.annosoft.auth.context.UserInfo;
import com.annosoft.auth.session.TokenSessionService;
import com.annosoft.auth.util.JwtUtil;
import com.annosoft.common.exception.BusinessException;
import com.annosoft.common.result.ErrorCode;
import com.annosoft.common.result.R;
import com.annosoft.server.auth.vo.LoginVO;
import jakarta.validation.constraints.NotBlank;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;
import java.util.UUID;

/**
 * 演示登录接口：校验通过后签发 JWT；
 * 若开启在线会话管理（anno.auth.online-manage=true），同时登记会话以支持在线追踪/强制下线。
 */
@RestController
@RequestMapping("/api/auth")
@Validated
public class AuthController {

    private final JwtUtil jwtUtil;
    private final AnnoAuthProperties authProperties;
    private final ObjectProvider<TokenSessionService> sessionServiceProvider;

    public AuthController(JwtUtil jwtUtil, AnnoAuthProperties authProperties,
                          ObjectProvider<TokenSessionService> sessionServiceProvider) {
        this.jwtUtil = jwtUtil;
        this.authProperties = authProperties;
        this.sessionServiceProvider = sessionServiceProvider;
    }

    public record LoginRequest(@NotBlank(message = "不能为空") String username,
                               @NotBlank(message = "不能为空") String password) {
    }

    @PostMapping("/login")
    public R<LoginVO> login(@RequestBody @Validated LoginRequest request) {
        // 演示用的写死账号，实际项目中应替换为数据库校验
        if (!"admin".equals(request.username()) || !"admin123".equals(request.password())) {
            throw new BusinessException(ErrorCode.USERNAME_OR_PASSWORD_ERROR);
        }
        UserInfo user = new UserInfo(1L, request.username());
        // 开启在线会话管理：登记会话并拿回 jti；未开启：仅生成随机 jti（纯无状态 JWT）
        String jti = Optional.ofNullable(sessionServiceProvider.getIfAvailable())
                .map(sessions -> sessions.register(user.userId(), user.username(), authProperties.expireSeconds()))
                .orElseGet(() -> UUID.randomUUID().toString().replace("-", ""));
        String token = jwtUtil.generateToken(user, jti);
        return R.ok(new LoginVO(token, user.username()));
    }
}
