package com.annosoft.server.bot.groupchat.service;

import com.annosoft.redis.config.AnnoRedisProperties;
import com.annosoft.server.bot.groupchat.config.GroupChatSettings;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * 闲聊插话节流（chatter 模式的第四道闸）：与 {@link BotGroupGate} 不同，本闸拦的是
 * 「进 AI 决策」而不是「发得出去」——chatter 模式下每条有文本的群消息都会触发决策，
 * 一个人连发五条就是五次决策五次接话，回复频率天然贴着消息频率走。
 * <p>
 * 三道节流叠加：
 * <ol>
 *   <li>对话流动性·消息维度：距 bot 上次发言已有 {@code chatter-min-human-messages} 条他人消息
 *       ——聊天活跃时话题在流动，可以插话；</li>
 *   <li>对话流动性·时间维度：距 bot 上次发言已过 {@code chatter-min-interval-seconds} 秒——
 *       节奏慢的群/单人慢聊不必攒满条数，时间到了即可再开口。与条数门槛是「或」的关系，
 *       两者都不满足（bot 刚说完、话也不多）才拦；</li>
 *   <li>决策窗口 + 概率：同群每 {@code chatter-decision-interval-seconds} 秒只掷一次骰，
 *       中了才调 AI。窗口用 {@code SET NX EX} 原子占位，占位成功即本窗口的唯一一次决策，
 *       未中则本窗口整体静默（否则连发 5 条会被连掷 5 次，40% 实际变成 92%）。</li>
 * </ol>
 * 被 @ / 回复 bot / 唤醒词的点名发言不走本闸（{@link BotGroupChatService} 只对 CHAT_JOIN 调用），
 * 点名必答的体验不受影响；dry-run 群同样跳过（调试期要能连续观察，与闸门约定一致）。
 */
@Slf4j
@Component
public class BotChatterThrottle {

    /**
     * 节流结果：rule 为 flow / window / probability / pass / skip（调用方标记为跳过）
     */
    public record ThrottleResult(boolean passed, String rule, String detail, int humanMessages,
                                 int minHumanMessages, long sinceAssistantSeconds, int minIntervalSeconds,
                                 long windowTtlSeconds, double probability) {

        public static ThrottleResult skipped(String detail) {
            return new ThrottleResult(true, "skip", detail, 0, 0, 0, 0, 0, 0);
        }

        public Map<String, Object> meta() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("rule", rule);
            map.put("humanMessages", humanMessages);
            map.put("minHumanMessages", minHumanMessages);
            map.put("sinceAssistantSeconds", sinceAssistantSeconds);
            map.put("minIntervalSeconds", minIntervalSeconds);
            map.put("windowTtlSeconds", windowTtlSeconds);
            map.put("probability", probability);
            return map;
        }
    }

    private final StringRedisTemplate redis;
    private final String prefix;
    private final GroupChatSettings settings;

    public BotChatterThrottle(StringRedisTemplate redis, AnnoRedisProperties redisProperties,
                              GroupChatSettings settings) {
        this.redis = redis;
        this.prefix = redisProperties.keyPrefix();
        this.settings = settings;
    }

    /**
     * 是否允许本次闲聊插话进 AI 决策（会消耗本窗口的决策机会）。
     * 流动性是消息/时间**或**门槛——条数够（聊天活跃，话题在流动）或时间到（节奏慢，
     * 没必要非要攒满条数才让 bot 再开口）任一满足即通过；两者都不够才拦。
     * 拦截原因在本类打 info 日志（观测用），调用方无需重复记录
     *
     * @param flow 对话流动性（{@link BotGroupChatStore#flowSinceLastAssistant}）
     */
    public ThrottleResult evaluate(long groupId, BotGroupChatStore.ChatterFlow flow) {
        var props = settings.current();
        int minHumans = props.chatterMinHumanMessages();
        int minSeconds = props.chatterMinIntervalSeconds();
        boolean everSpoke = flow.lastAssistantAt() > 0;
        long sinceAssistant = everSpoke ? Math.max(0, Instant.now().getEpochSecond() - flow.lastAssistantAt()) : 0;
        boolean enoughMessages = flow.humanMessages() >= minHumans;
        boolean enoughTime = !everSpoke || sinceAssistant >= minSeconds;
        double probability = props.chatterProbability();
        if (!enoughMessages && !enoughTime) {
            log.info("闲聊拦截(流动性不足: {}/{} 条, {}/{}s): groupId={}",
                    flow.humanMessages(), minHumans, sinceAssistant, minSeconds, groupId);
            return new ThrottleResult(false, "flow",
                    "对话流动性不足（距上次发言 " + flow.humanMessages() + "/" + minHumans + " 条 · "
                            + sinceAssistant + "/" + minSeconds + "s）",
                    flow.humanMessages(), minHumans, sinceAssistant, minSeconds, 0, probability);
        }
        // SET NX EX：占位成功 = 本窗口的唯一一次决策机会；空窗期内的后续消息零 AI 调用
        Boolean claimed = redis.opsForValue().setIfAbsent(decisionKey(groupId), "1",
                Duration.ofSeconds(props.chatterDecisionIntervalSeconds()));
        if (!Boolean.TRUE.equals(claimed)) {
            long ttl = ttlSeconds(decisionKey(groupId), props.chatterDecisionIntervalSeconds());
            return new ThrottleResult(false, "window", "决策窗口已占用（剩余 " + ttl + "s）",
                    flow.humanMessages(), minHumans, sinceAssistant, minSeconds, ttl, probability);
        }
        if (ThreadLocalRandom.current().nextDouble() >= probability) {
            log.info("闲聊拦截(概率未中 p={}): groupId={}", probability, groupId);
            return new ThrottleResult(false, "probability",
                    "概率未中（p=" + probability + "，本窗口静默）",
                    flow.humanMessages(), minHumans, sinceAssistant, minSeconds, 0, probability);
        }
        String flowPart = everSpoke
                ? flow.humanMessages() + "/" + minHumans + " 条或 " + sinceAssistant + "/" + minSeconds + "s"
                : "从未发言，时间门槛自然放行";
        return new ThrottleResult(true, "pass",
                "流动性满足（" + flowPart + "）→ 窗口掷骰命中（p=" + probability + "）",
                flow.humanMessages(), minHumans, sinceAssistant, minSeconds, 0, probability);
    }

    private long ttlSeconds(String key, long fallback) {
        Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
        return ttl == null || ttl < 0 ? fallback : ttl;
    }

    private String decisionKey(long groupId) {
        return prefix + "onebot:grp-chatter:" + groupId;
    }
}
