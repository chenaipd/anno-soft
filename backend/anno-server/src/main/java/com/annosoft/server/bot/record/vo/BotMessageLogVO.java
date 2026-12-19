package com.annosoft.server.bot.record.vo;

import com.annosoft.server.bot.record.persistence.BotMessageLogEntity;

import java.time.LocalDateTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 消息审计日志 VO：服务端默认脱敏 chatId/senderId，不透出原始 mediaUrls 直链。
 */
public record BotMessageLogVO(
        Long id,
        String sessionType,
        String chatIdMasked,
        String senderIdMasked,
        String senderNickname,
        String direction,
        String status,
        String contentPreview,
        String content,
        String imageDesc,
        boolean hasMedia,
        Long messageId,
        LocalDateTime messageTime,
        LocalDateTime createTime) {

    private static final int PREVIEW_MAX_LENGTH = 160;
    private static final Pattern CQ_MEDIA_URL =
            Pattern.compile("(\\[CQ:(?:image|record|video),[^\\]]*?url=)([^,\\]]+)");
    private static final Pattern CQ_AT_QQ =
            Pattern.compile("(\\[CQ:at,[^\\]]*?qq=)(\\d+)");

    public static BotMessageLogVO from(BotMessageLogEntity entity, boolean masked) {
        String safeContent = sanitizeContent(entity.getContent(), masked);
        boolean hasMedia = entity.getMediaUrls() != null && !entity.getMediaUrls().isBlank();
        return new BotMessageLogVO(
                entity.getId(),
                entity.getSessionType(),
                maskId(entity.getChatId(), masked),
                maskId(entity.getSenderId(), masked),
                entity.getSenderNickname(),
                entity.getDirection(),
                entity.getStatus(),
                preview(safeContent, PREVIEW_MAX_LENGTH),
                safeContent,
                entity.getImageDesc(),
                hasMedia,
                entity.getMessageId(),
                entity.getMessageTime(),
                entity.getCreateTime()
        );
    }

    public static String maskId(Long id, boolean masked) {
        return id == null ? "—" : maskId(String.valueOf(id), masked);
    }

    public static String maskId(String raw, boolean masked) {
        if (raw == null || raw.isBlank()) {
            return "—";
        }
        if (!masked) {
            return raw;
        }
        if (raw.length() <= 4) {
            return "****";
        }
        return "****" + raw.substring(raw.length() - 4);
    }

    private static String sanitizeContent(String content, boolean masked) {
        if (content == null || !masked) {
            return content;
        }
        String withoutUrls = CQ_MEDIA_URL.matcher(content).replaceAll("$1[已脱敏]");
        Matcher atMatcher = CQ_AT_QQ.matcher(withoutUrls);
        StringBuilder sb = new StringBuilder();
        while (atMatcher.find()) {
            String replacement = atMatcher.group(1) + maskId(atMatcher.group(2), true);
            atMatcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        atMatcher.appendTail(sb);
        return sb.toString();
    }

    private static String preview(String text, int maxLen) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String compact = text.replaceAll("\\s+", " ").trim();
        if (compact.length() <= maxLen) {
            return compact;
        }
        return compact.substring(0, maxLen) + "…";
    }
}
