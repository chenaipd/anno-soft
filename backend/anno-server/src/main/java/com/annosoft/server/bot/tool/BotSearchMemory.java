package com.annosoft.server.bot.tool;

import com.annosoft.redis.config.AnnoRedisProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * 会话级搜索资料记忆（Redis List）：把每次联网搜索的精简结果按会话存一份，供追问时直接复用，
 * 避免「答案就在刚搜到的资料里、bot 却二次搜索」。私聊按 userId、群聊按 groupId 隔离。
 * <p>
 * 背景：搜索工具拿回的完整结果只在那一次 AI 调用内部用来组织短回复，用完即丢；上下文只存短回复，
 * 追问（「mvp 是谁」「四图比分」）需要的细节往往在被省略的资料里。这里把精简资料留住，每轮拼进
 * 系统提示词当参考，模型追问时直接命中、无需重搜。
 * <p>
 * 会话 scope 经 ThreadLocal 传递：chat 服务在 AI 调用前 {@link #begin}、finally {@link #end}；
 * Spring AI 工具同步执行在同一虚拟线程上，{@link #remember} 读得到 scope。只留最近 MAX_SEARCHES 次、
 * TTL 与上下文同寿命；精简形态（标题+日期+短摘要）控 token，群聊 chatter 高频每轮注入也不至于太重。
 * websearch 关闭时本 Bean 不存在，chat 服务经 ObjectProvider 拿到 null，搜索记忆逻辑整体跳过。
 */
@Component
@ConditionalOnProperty(prefix = "anno.websearch", name = "enabled", havingValue = "true")
public class BotSearchMemory {

    private static final ThreadLocal<String> SCOPE = new ThreadLocal<>();

    /** 保留最近几次搜索的精简资料（追问可能跨一两次搜索回指） */
    private static final int MAX_SEARCHES = 2;

    private static final Duration TTL = Duration.ofMinutes(30);

    private final StringRedisTemplate redis;
    private final String prefix;

    public BotSearchMemory(StringRedisTemplate redis, AnnoRedisProperties redisProperties) {
        this.redis = redis;
        this.prefix = redisProperties.keyPrefix();
    }

    /** AI 调用前设会话 scope：scope="p" 私聊 / "g" 群聊，id=userId/groupId */
    public void begin(String scope, long id) {
        SCOPE.set(prefix + "onebot:searchmem:" + scope + ":" + id);
    }

    /** AI 调用后清 ThreadLocal（finally 调用，用完即清） */
    public void end() {
        SCOPE.remove();
    }

    /** 工具搜到结果后存精简资料；无 scope（未走 chat 编排）或空资料时跳过 */
    public void remember(String query, String compactFeed) {
        String key = SCOPE.get();
        if (key == null || compactFeed == null || compactFeed.isBlank()) {
            return;
        }
        String entry = "【查: " + query + "】\n" + compactFeed;
        redis.opsForList().rightPush(key, entry);
        redis.opsForList().trim(key, -MAX_SEARCHES, -1);
        redis.expire(key, TTL);
    }

    /** 取本会话最近搜索的精简资料拼提示词；无则空串（调用方据此省略整块，零开销） */
    public String recall() {
        String key = SCOPE.get();
        if (key == null) {
            return "";
        }
        List<String> entries = redis.opsForList().range(key, 0, -1);
        if (entries == null || entries.isEmpty()) {
            return "";
        }
        return String.join("\n\n", entries);
    }
}