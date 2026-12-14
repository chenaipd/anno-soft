package com.annosoft.auth.session;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 基于 Redis 的会话登记实现。
 * key:   {prefix}{userId}:{jti}
 * value: {"username":"...","loginTime":...}（TTL = token 有效期）
 */
public class RedisTokenSessionService implements TokenSessionService {

    private final StringRedisTemplate redisTemplate;
    private final String keyPrefix;

    public RedisTokenSessionService(StringRedisTemplate redisTemplate, String keyPrefix) {
        this.redisTemplate = redisTemplate;
        this.keyPrefix = keyPrefix;
    }

    @Override
    public String register(Long userId, String username, long expireSeconds) {
        String jti = UUID.randomUUID().toString().replace("-", "");
        JSONObject value = new JSONObject();
        value.set("username", username);
        value.set("loginTime", System.currentTimeMillis());
        redisTemplate.opsForValue().set(key(userId, jti), value.toString(), Duration.ofSeconds(expireSeconds));
        return jti;
    }

    @Override
    public boolean isAlive(Long userId, String jti) {
        return Boolean.TRUE.equals(redisTemplate.hasKey(key(userId, jti)));
    }

    @Override
    public void renew(Long userId, String jti, long expireSeconds) {
        redisTemplate.expire(key(userId, jti), Duration.ofSeconds(expireSeconds));
    }

    @Override
    public void revoke(Long userId, String jti) {
        redisTemplate.delete(key(userId, jti));
    }

    @Override
    public void revokeAll(Long userId) {
        List<String> keys = scanKeys(keyPrefix + userId + ":*");
        if (!keys.isEmpty()) {
            redisTemplate.delete(keys);
        }
    }

    @Override
    public List<OnlineSession> listOnline() {
        List<OnlineSession> sessions = new ArrayList<>();
        for (String key : scanKeys(keyPrefix + "*")) {
            // key: {prefix}{userId}:{jti}
            String rest = key.substring(keyPrefix.length());
            int idx = rest.indexOf(':');
            if (idx <= 0) {
                continue;
            }
            Long userId = Long.valueOf(rest.substring(0, idx));
            String jti = rest.substring(idx + 1);
            String value = redisTemplate.opsForValue().get(key);
            String username = null;
            long loginTime = 0;
            if (value != null) {
                JSONObject json = JSONUtil.parseObj(value);
                username = json.getStr("username");
                loginTime = json.getLong("loginTime", 0L);
            }
            sessions.add(new OnlineSession(userId, username, jti, loginTime));
        }
        return sessions;
    }

    private String key(Long userId, String jti) {
        return keyPrefix + userId + ":" + jti;
    }

    private List<String> scanKeys(String pattern) {
        List<String> keys = new ArrayList<>();
        ScanOptions options = ScanOptions.scanOptions().match(pattern).count(100).build();
        try (Cursor<String> cursor = redisTemplate.scan(options)) {
            while (cursor.hasNext()) {
                keys.add(cursor.next());
            }
        }
        return keys;
    }
}
