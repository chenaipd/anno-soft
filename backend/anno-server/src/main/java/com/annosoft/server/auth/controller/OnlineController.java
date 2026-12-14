package com.annosoft.server.auth.controller;

import com.annosoft.auth.session.OnlineSession;
import com.annosoft.auth.session.TokenSessionService;
import com.annosoft.common.exception.BusinessException;
import com.annosoft.common.result.ErrorCode;
import com.annosoft.common.result.R;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Optional;

/**
 * 在线会话管理接口（需 anno.auth.online-manage=true 且配置 Redis）
 */
@RestController
@RequestMapping("/api/online")
public class OnlineController {

    private final ObjectProvider<TokenSessionService> sessionServiceProvider;

    public OnlineController(ObjectProvider<TokenSessionService> sessionServiceProvider) {
        this.sessionServiceProvider = sessionServiceProvider;
    }

    /**
     * 在线用户列表
     */
    @GetMapping
    public R<List<OnlineSession>> list() {
        return R.ok(requiredService().listOnline());
    }

    /**
     * 强制某用户全部下线（改密码/封禁场景）
     */
    @DeleteMapping("/{userId}")
    public R<Void> kickAll(@PathVariable Long userId) {
        requiredService().revokeAll(userId);
        return R.ok();
    }

    /**
     * 强制单条会话下线（指定设备）
     */
    @DeleteMapping("/{userId}/{jti}")
    public R<Void> kickOne(@PathVariable Long userId, @PathVariable String jti) {
        requiredService().revoke(userId, jti);
        return R.ok();
    }

    private TokenSessionService requiredService() {
        return Optional.ofNullable(sessionServiceProvider.getIfAvailable())
                .orElseThrow(() -> new BusinessException(ErrorCode.BAD_REQUEST, "在线会话管理未开启（anno.auth.online-manage）"));
    }
}
