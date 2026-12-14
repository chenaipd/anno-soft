package com.annosoft.server.bot.chat;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.annosoft.redis.config.AnnoRedisProperties;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * 会话上下文存储（Redis List，替代 MVP 的进程内 Guava Cache）：每用户一个 List，
 * 元素为 JSON 编码的单条消息，key = {@code anno:onebot:ctx:<userId>}。
 * <p>
 * 追加 = RPUSH + LTRIM 保尾 16 条 + EXPIRE 30 分钟滑动续期，三步都是 Redis 原子命令，
 * 同用户并发消息不会损坏结构（回复交错是另一问题，见 QQBotAppService 的 TODO）；
 * AI 失败回滚用 Lua 比较队尾编码值后精确弹出——盲目 RPOP 会误删并发进入的更新消息。
 */
@Component
public class BotChatContextStore {

    /**
     * 保留的最大消息条数（8 轮问答 = 16 条），AI 注意力窗口有限，丢最旧的比全塞更稳
     */
    private static final int MAX_HISTORY = 16;

    /**
     * 30 分钟不说话自动清空（每次追加续期，滑动过期）
     */
    private static final Duration TTL = Duration.ofMinutes(30);

    private static final String ROLE_USER = "user";
    private static final String ROLE_ASSISTANT = "assistant";

    /**
     * 仅当队尾仍是“那一问”的编码值时才弹出
     */
    private static final DefaultRedisScript<Long> ROLLBACK_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('lindex', KEYS[1], -1) == ARGV[1] then
                return redis.call('rpop', KEYS[1])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;
    private final String prefix;

    public BotChatContextStore(StringRedisTemplate redis, AnnoRedisProperties redisProperties) {
        this.redis = redis;
        this.prefix = redisProperties.keyPrefix();
    }

    /**
     * 追加用户消息，返回它的存储编码——AI 调用失败时原样传给 {@link #rollbackLast} 精确回滚
     */
    public String appendUser(long userId, String text) {
        return append(key(userId), ROLE_USER, text);
    }

    /**
     * 追加 AI 回复
     */
    public void appendAssistant(long userId, String reply) {
        append(key(userId), ROLE_ASSISTANT, reply);
    }

    /**
     * 读出当前上下文（含最近追加的一问），按序构造 Spring AI 消息
     */
    public List<Message> snapshot(long userId) {
        List<String> lines = redis.opsForList().range(key(userId), 0, -1);
        if (lines == null || lines.isEmpty()) {
            return List.of();
        }
        return lines.stream().map(BotChatContextStore::toMessage).toList();
    }

    /**
     * AI 调用失败回滚最后一问：队尾编码值与传入不一致（并发新消息已进入）则不动
     */
    public void rollbackLast(long userId, String expectedJson) {
        redis.execute(ROLLBACK_SCRIPT, List.of(key(userId)), expectedJson);
    }

    private String append(String key, String role, String content) {
        String json = JSONUtil.createObj().set("role", role).set("content", content).toString();
        redis.opsForList().rightPush(key, json);
        redis.opsForList().trim(key, -MAX_HISTORY, -1);
        redis.expire(key, TTL);
        return json;
    }

    private static Message toMessage(String json) {
        JSONObject obj = JSONUtil.parseObj(json);
        String content = obj.getStr("content");
        return ROLE_ASSISTANT.equals(obj.getStr("role"))
                ? new AssistantMessage(content)
                : new UserMessage(content);
    }

    private String key(long userId) {
        return prefix + "onebot:ctx:" + userId;
    }
}
