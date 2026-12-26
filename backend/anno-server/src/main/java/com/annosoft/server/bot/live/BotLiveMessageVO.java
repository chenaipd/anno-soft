package com.annosoft.server.bot.live;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.annosoft.server.bot.record.persistence.BotMessageLogEntity;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * 实时群聊监看消息 VO：明文（管理端本地使用，不走审计脱敏口径），携带媒体直链与视觉描述。
 * 媒体直链来自协议端 rkey，有时效（过期会 403），前端做好加载失败占位。
 */
public record BotLiveMessageVO(
        Long id,
        String sessionType,
        long chatId,
        Long senderId,
        String senderNickname,
        String direction,
        String status,
        String content,
        String imageDesc,
        List<MediaItem> media,
        long messageId,
        long messageTime,
        long createTime) {

    public record MediaItem(String type, String url) {
    }

    public static BotLiveMessageVO from(BotMessageLogEntity entity) {
        return new BotLiveMessageVO(
                entity.getId(),
                entity.getSessionType(),
                entity.getChatId() == null ? 0L : entity.getChatId(),
                entity.getSenderId(),
                entity.getSenderNickname(),
                entity.getDirection(),
                entity.getStatus(),
                entity.getContent(),
                entity.getImageDesc(),
                parseMedia(entity.getMediaUrls()),
                entity.getMessageId() == null ? 0L : entity.getMessageId(),
                toEpochMilli(entity.getMessageTime()),
                toEpochMilli(entity.getCreateTime()));
    }

    private static List<MediaItem> parseMedia(String mediaUrls) {
        if (mediaUrls == null || mediaUrls.isBlank()) {
            return List.of();
        }
        try {
            JSONArray arr = JSONUtil.parseArray(mediaUrls);
            List<MediaItem> list = new ArrayList<>(arr.size());
            for (Object o : arr) {
                if (o instanceof JSONObject obj) {
                    String url = obj.getStr("url");
                    if (url != null && !url.isBlank()) {
                        String type = obj.getStr("type", "image");
                        list.add(new MediaItem(type == null || type.isBlank() ? "image" : type, url));
                    }
                }
            }
            return list;
        } catch (Exception e) {
            return List.of();
        }
    }

    private static long toEpochMilli(LocalDateTime time) {
        return time == null ? 0L : time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }
}
