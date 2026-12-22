package com.annosoft.server.bot.chat;

import com.annosoft.onebot.client.OneBotClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 合并转发消息读取器：上报事件里转发只有占位码 [CQ:forward,id=x]（不含内容），
 * 本类检测到占位码时调 NapCat get_forward_msg 拉取内部记录，替换为「【合并转发】+
 * 每条 显示名: 文本」的可读多行文本——AI 上下文、落库 content 共用这一份文本。
 * <p>
 * 无转发的消息原样返回（零开销）；拉取失败占位为「[合并转发（读取失败）]」不阻断回复；
 * 嵌套转发只解一层（内层以 [转发] 占位）；条数/长度截断在 OneBotClient 内完成。
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "anno.onebot", name = "enabled", havingValue = "true")
public class BotForwardReader {

    private static final Pattern CQ_FORWARD_ID = Pattern.compile("\\[CQ:forward,id=(-?\\d+)]");

    private final OneBotClient oneBotClient;

    public BotForwardReader(OneBotClient oneBotClient) {
        this.oneBotClient = oneBotClient;
    }

    /** 消息含合并转发时替换占位码为可读内容，否则原样返回 */
    public String resolve(String rawMessage) {
        if (rawMessage == null || !rawMessage.contains("[CQ:forward,")) {
            return rawMessage;
        }
        Matcher matcher = CQ_FORWARD_ID.matcher(rawMessage);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(sb, Matcher.quoteReplacement(readForward(Long.parseLong(matcher.group(1)))));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private String readForward(long messageId) {
        List<String> nodes = oneBotClient.getForwardMsg(messageId);
        return nodes.isEmpty()
                ? "[合并转发（读取失败）]"
                : "【合并转发】\n" + String.join("\n", nodes);
    }
}
