package com.annosoft.server.bot.groupchat.service;

import com.annosoft.onebot.event.OneBotEvent;
import com.annosoft.server.bot.groupchat.config.GroupChatProperties;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 群聊触发判断（三层漏斗第一层，规则层零 token）：命中 @机器人 / 回复了 bot 的消息 /
 * 唤醒词 任一才进入 AI 决策，其余消息只进上下文和落库。
 * 优先级 @ &gt; 回复 &gt; 唤醒词——同一条消息命中多个时只取最高优先级，AI 一次只需要一个触发描述。
 */
@Component
public class BotGroupTrigger {

    public enum Signal {
        /**
         * 被 @
         */
        AT("有人 @ 了你"),
        /**
         * 回复了 bot 发出的消息
         */
        REPLY("有人回复了你刚才在群里说的消息"),
        /**
         * 文本包含唤醒词
         */
        WAKE_WORD("有人叫了你的名字"),
        /**
         * 群里正在闲聊，没人特意点名（chatter 模式下由 AI 自行判断是否插话）
         */
        CHAT_JOIN("群里正在闲聊，没有人特意叫你，要不要自然地接一句由你判断");

        /**
         * 给 AI 的触发描述（一段式决策时让它知道被点名的形式）
         */
        private final String description;

        Signal(String description) {
            this.description = description;
        }

        String description() {
            return description;
        }
    }

    /**
     * @param repliedMessageId REPLY 触发时被回复的消息 id，其余为 0（仅日志观测用）
     */
    public record Result(Signal signal, long repliedMessageId) {
    }

    private static final Pattern CQ_REPLY_ID = Pattern.compile("\\[CQ:reply,id=(-?\\d+)]");

    /**
     * 剥 CQ 码取纯文本（唤醒词只匹配人打的字，不匹配协议标记）
     */
    private static final Pattern CQ_CODE = Pattern.compile("\\[CQ:[^]]+]");

    private final BotGroupChatStore store;
    private final List<String> wakeWords;
    private final boolean chatter;

    public BotGroupTrigger(BotGroupChatStore store, GroupChatProperties properties) {
        this.store = store;
        this.wakeWords = properties.wakeWords();
        this.chatter = properties.chatter();
    }

    /**
     * @return 空 = 无触发信号（直接放弃，零 token）
     */
    public Optional<Result> evaluate(OneBotEvent.GroupMessage event) {
        String raw = event.rawMessage();
        if (raw.contains("[CQ:at,qq=" + event.selfId() + "]")) {
            return Optional.of(new Result(Signal.AT, 0));
        }
        Matcher reply = CQ_REPLY_ID.matcher(raw);
        if (reply.find()) {
            long repliedId = Long.parseLong(reply.group(1));
            if (store.isOwnMessage(event.groupId(), repliedId)) {
                return Optional.of(new Result(Signal.REPLY, repliedId));
            }
        }
        String plainText = CQ_CODE.matcher(raw).replaceAll("").toLowerCase(Locale.ROOT);
        for (String word : wakeWords) {
            if (plainText.contains(word.toLowerCase(Locale.ROOT))) {
                return Optional.of(new Result(Signal.WAKE_WORD, 0));
            }
        }
        // chatter 模式：有文本的普通消息也进 AI 决策（插不插话模型定，NO_REPLY 兜底）；纯图/表情不触发
        if (chatter && !plainText.isBlank()) {
            return Optional.of(new Result(Signal.CHAT_JOIN, 0));
        }
        return Optional.empty();
    }
}
