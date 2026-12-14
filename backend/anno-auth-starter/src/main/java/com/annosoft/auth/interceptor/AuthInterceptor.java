package com.annosoft.auth.interceptor;

import com.annosoft.auth.config.AnnoAuthProperties;
import com.annosoft.auth.context.UserContext;
import com.annosoft.auth.session.TokenSessionService;
import com.annosoft.auth.token.TokenPayload;
import com.annosoft.auth.util.JwtUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 登录拦截器：校验 token 并填充 UserContext，请求结束后清理。
 * 若开启在线会话管理（online-manage），验签通过后还需会话存在（被强制下线的 token 即使未过期也会被拒）。
 */
public class AuthInterceptor implements HandlerInterceptor {

    private final JwtUtil jwtUtil;
    private final AnnoAuthProperties properties;
    /**
     * online-manage 关闭时为 null（纯无状态 JWT）
     */
    private final TokenSessionService sessionService;

    public AuthInterceptor(JwtUtil jwtUtil, AnnoAuthProperties properties, TokenSessionService sessionService) {
        this.jwtUtil = jwtUtil;
        this.properties = properties;
        this.sessionService = sessionService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String token = resolveToken(request);
        if (token == null || token.isBlank()) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return false;
        }
        TokenPayload payload = jwtUtil.parseToken(token);
        if (sessionService != null) {
            Long userId = payload.user().userId();
            if (!sessionService.isAlive(userId, payload.jti())) {
                // token 有效但会话已删除：被强制下线
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                return false;
            }
            if (properties.slidingRenewal()) {
                sessionService.renew(userId, payload.jti(), properties.expireSeconds());
            }
        }
        UserContext.set(payload.user());
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        UserContext.clear();
    }

    private String resolveToken(HttpServletRequest request) {
        String value = request.getHeader(properties.header());
        if (value != null && value.startsWith("Bearer ")) {
            return value.substring(7);
        }
        return value;
    }
}
