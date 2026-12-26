package com.annosoft.server.bot.live;

import com.annosoft.server.bot.persona.persistence.BotGroupProfileEntity;
import com.annosoft.server.bot.persona.service.BotGroupProfileLoader;
import com.annosoft.server.bot.record.persistence.BotMessageLogEntity;
import com.annosoft.server.bot.record.persistence.BotMessageLogMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 实时群聊监看只读查询：最近活跃群列表 + 某群的历史时间线（明文，供本地管理端监看）。
 * 新消息与决策实时推送走 {@link BotLiveHub}，本类只管拉历史。
 */
@Slf4j
@Service
@ConditionalOnProperty(prefix = "anno.mybatis", name = "enabled", havingValue = "true")
public class BotLiveService {

    private static final int PREVIEW_MAX = 48;

    private final BotMessageLogMapper messageLogMapper;
    private final ObjectProvider<BotGroupProfileLoader> profileLoaderProvider;

    public BotLiveService(BotMessageLogMapper messageLogMapper,
                          ObjectProvider<BotGroupProfileLoader> profileLoaderProvider) {
        this.messageLogMapper = messageLogMapper;
        this.profileLoaderProvider = profileLoaderProvider;
    }

    public List<BotLiveGroupVO> recentGroups(int limit) {
        int safeLimit = Math.clamp(limit, 1, 100);
        List<Map<String, Object>> rows;
        try {
            rows = messageLogMapper.selectRecentGroupSummaries(safeLimit);
        } catch (Exception e) {
            log.warn("查询最近群聊列表失败: {}", e.getMessage());
            return List.of();
        }
        BotGroupProfileLoader loader = profileLoaderProvider.getIfAvailable();
        List<BotLiveGroupVO> groups = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            long chatId = toLong(row, "chat_id");
            if (chatId <= 0) {
                continue;
            }
            BotGroupProfileEntity profile = loader == null ? null : loader.loadProfile(chatId);
            groups.add(new BotLiveGroupVO(
                    chatId,
                    profile == null ? null : profile.getGroupName(),
                    profile == null ? null : profile.getPresetKey(),
                    toEpochMilli(get(row, "last_time")),
                    toLong(row, "message_count"),
                    preview(toStr(row, "last_content")),
                    toStr(row, "last_direction"),
                    toStr(row, "last_status")
            ));
        }
        return groups;
    }

    /**
     * 某群最近 limit 条消息（时间升序返回，直接给前端时间线渲染）
     */
    public List<BotLiveMessageVO> history(long chatId, int limit) {
        int safeLimit = Math.clamp(limit, 1, 200);
        List<BotMessageLogEntity> rows = messageLogMapper.selectGroupHistory(chatId, safeLimit);
        List<BotLiveMessageVO> list = new ArrayList<>(rows.size());
        for (BotMessageLogEntity row : rows) {
            list.add(BotLiveMessageVO.from(row));
        }
        Collections.reverse(list);
        return list;
    }

    private static Object get(Map<String, Object> row, String key) {
        if (row == null) {
            return null;
        }
        Object val = row.get(key);
        return val != null ? val : row.get(key.toUpperCase());
    }

    private static long toLong(Map<String, Object> row, String key) {
        Object val = get(row, key);
        if (val instanceof Number number) {
            return number.longValue();
        }
        if (val instanceof String s && !s.isBlank()) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
                return 0L;
            }
        }
        return 0L;
    }

    private static String toStr(Map<String, Object> row, String key) {
        Object val = get(row, key);
        return val == null ? "" : String.valueOf(val);
    }

    private static long toEpochMilli(Object value) {
        if (value == null) {
            return 0L;
        }
        if (value instanceof LocalDateTime time) {
            return time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        }
        if (value instanceof Timestamp ts) {
            return ts.getTime();
        }
        if (value instanceof java.util.Date date) {
            return date.getTime();
        }
        if (value instanceof Number number) {
            long raw = number.longValue();
            return raw < 100_000_000_000L ? raw * 1000L : raw;
        }
        return 0L;
    }

    /**
     * 列表预览：CQ 码转可读占位（图片/语音/视频/表情），其余剥离，压空白截断
     */
    static String preview(String content) {
        if (content == null || content.isBlank()) {
            return "";
        }
        String text = content
                .replaceAll("(?i)\\[CQ:image[^\\]]*]", "[图片]")
                .replaceAll("(?i)\\[CQ:record[^\\]]*]", "[语音]")
                .replaceAll("(?i)\\[CQ:video[^\\]]*]", "[视频]")
                .replaceAll("(?i)\\[CQ:face[^\\]]*]", "[表情]")
                .replaceAll("\\[CQ:[^\\]]*]", "")
                .replaceAll("\\s+", " ")
                .trim();
        return text.length() <= PREVIEW_MAX ? text : text.substring(0, PREVIEW_MAX) + "…";
    }
}
