package com.annosoft.auth.session;

/**
 * token 会话登记：JWT 本身无状态，本服务在 Redis 中维护"会话白名单"，
 * 请求需同时通过验签 + 会话存在性双重校验，从而支持在线追踪与强制下线。
 */
public interface TokenSessionService {

    /**
     * 登录登记：生成 jti 并写入会话记录（TTL = token 有效期），返回 jti
     */
    String register(Long userId, String username, long expireSeconds);

    /**
     * 会话是否存活（token 有效但会话被删 → 视为已下线）
     */
    boolean isAlive(Long userId, String jti);

    /**
     * 续期（滑动过期）：重置会话 TTL 与 token 有效期对齐
     */
    void renew(Long userId, String jti, long expireSeconds);

    /**
     * 踢掉单条会话（指定设备/终端）
     */
    void revoke(Long userId, String jti);

    /**
     * 踢掉某用户的全部会话（改密码、封禁场景）
     */
    void revokeAll(Long userId);

    /**
     * 在线会话列表
     */
    java.util.List<OnlineSession> listOnline();
}
