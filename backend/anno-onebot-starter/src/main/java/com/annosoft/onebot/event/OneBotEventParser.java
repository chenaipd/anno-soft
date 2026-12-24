package com.annosoft.onebot.event;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONException;
import cn.hutool.json.JSONUtil;

/**
 * OneBot 11 上报 JSON → 事件 record 的解析器（纯函数，无状态）。
 * <p>
 * 取 {@code raw_message}（CQ 码字符串）而非 {@code message}：后者的形态由协议端的
 * messagePostFormat 决定（array 时是 JSON 数组），raw_message 恒为字符串，解析更稳。
 * raw_message 先经 {@link OneBotCqNormalizer} 归一化各家 CQ 参数方言（subType/at name 等）。
 */
public final class OneBotEventParser {

    private OneBotEventParser() {
    }

    public static OneBotEvent parse(String body) {
        JSONObject json;
        try {
            json = JSONUtil.parseObj(body);
        } catch (JSONException e) {
            return new OneBotEvent.Other("invalid", body);
        }
        String postType = json.getStr("post_type", "");
        if (!"message".equals(postType)) {
            return new OneBotEvent.Other(postType, body);
        }
        long time = json.getLong("time", 0L);
        long selfId = json.getLong("self_id", 0L);
        long userId = json.getLong("user_id", 0L);
        long messageId = json.getLong("message_id", 0L);
        String rawMessage = OneBotCqNormalizer.normalize(json.getStr("raw_message", ""));
        OneBotEvent.Sender sender = parseSender(json.getJSONObject("sender"));
        return switch (json.getStr("message_type", "")) {
            case "private" -> new OneBotEvent.PrivateMessage(time, selfId, userId, messageId, rawMessage, sender);
            case "group" -> new OneBotEvent.GroupMessage(time, selfId, userId,
                    json.getLong("group_id", 0L), messageId, rawMessage, sender);
            default -> new OneBotEvent.Other(postType, body);
        };
    }

    private static OneBotEvent.Sender parseSender(JSONObject sender) {
        if (sender == null) {
            return new OneBotEvent.Sender(0L, "", "", "");
        }
        return new OneBotEvent.Sender(
                sender.getLong("user_id", 0L),
                sender.getStr("nickname", ""),
                sender.getStr("card", ""),
                sender.getStr("role", ""));
    }
}
