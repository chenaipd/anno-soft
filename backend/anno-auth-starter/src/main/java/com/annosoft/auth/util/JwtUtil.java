package com.annosoft.auth.util;

import com.annosoft.auth.context.UserInfo;
import com.annosoft.auth.token.TokenPayload;
import com.annosoft.common.exception.BusinessException;
import com.annosoft.common.result.ErrorCode;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jwts;
import javax.crypto.SecretKey;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;
import lombok.Getter;

import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT 工具：生成 / 解析 token。
 * token 中包含 jti（会话唯一 ID），配合 TokenSessionService 可实现在线追踪与强制下线。
 */
public class JwtUtil {

    private final SecretKey key;
    @Getter
    private final long expireSeconds;

    public JwtUtil(String secret, long expireSeconds) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expireSeconds = expireSeconds;
    }

    /**
     * 生成 token（jti 由调用方生成，一般为 UUID）
     */
    public String generateToken(UserInfo user, String jti) {
        Date now = new Date();
        return Jwts.builder()
                .id(jti)
                .subject(user.username())
                .claim("userId", user.userId())
                .issuedAt(now)
                .expiration(new Date(now.getTime() + expireSeconds * 1000))
                .signWith(key)
                .compact();
    }

    /**
     * 解析 token，无效或过期抛 BusinessException(UNAUTHORIZED)
     */
    public TokenPayload parseToken(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            Long userId = claims.get("userId", Long.class);
            UserInfo user = new UserInfo(userId, claims.getSubject());
            return new TokenPayload(user, claims.getId());
        } catch (ExpiredJwtException e) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "登录已过期，请重新登录");
        } catch (SignatureException | IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID);
        }
    }
}
