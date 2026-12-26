package com.annosoft.server.bot.insights.service;

import com.annosoft.server.bot.persona.persistence.BotGroupProfileEntity;
import com.annosoft.server.bot.persona.persistence.BotGroupProfileMapper;
import com.annosoft.server.bot.record.persistence.BotMessageLogMapper;
import com.annosoft.server.bot.insights.vo.BotInsightsVO;
import com.annosoft.server.bot.trace.BotDecisionTrace;
import com.annosoft.server.bot.trace.BotDecisionTraceRecorder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 群聊数据洞察只读聚合：MySQL 按群/时间窗口出统计，近期决策来自 trace 记录器（最多 300 条）。
 */
@Slf4j
@Service
@ConditionalOnProperty(prefix = "anno.mybatis", name = "enabled", havingValue = "true")
public class BotInsightsService {

    private static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final BotMessageLogMapper messageLogMapper;
    private final BotDecisionTraceRecorder traceRecorder;
    private final ObjectProvider<BotGroupProfileMapper> profileMapperProvider;

    public BotInsightsService(BotMessageLogMapper messageLogMapper,
                              BotDecisionTraceRecorder traceRecorder,
                              ObjectProvider<BotGroupProfileMapper> profileMapperProvider) {
        this.messageLogMapper = messageLogMapper;
        this.traceRecorder = traceRecorder;
        this.profileMapperProvider = profileMapperProvider;
    }

    public BotInsightsVO overview(Long groupId, int days) {
        int safeDays = Math.clamp(days, 1, 365);
        Long safeGroup = groupId != null && groupId > 0 ? groupId : null;
        LocalDateTime since = LocalDate.now().minusDays(safeDays - 1L).atStartOfDay();

        Map<String, Object> summaryRow = messageLogMapper.selectInsightSummary(safeGroup, since);
        long total = toLong(summaryRow, "total");
        long inbound = toLong(summaryRow, "inbound");
        long outbound = toLong(summaryRow, "outbound");
        long activeDays = toLong(summaryRow, "active_days");

        List<BotInsightsVO.DailyPoint> daily = messageLogMapper.selectInsightDaily(safeGroup, since).stream()
                .map(row -> new BotInsightsVO.DailyPoint(
                        toStr(row, "day"), toLong(row, "inbound"), toLong(row, "outbound")))
                .toList();

        List<BotInsightsVO.HeatmapCell> heatmap = messageLogMapper.selectInsightHeatmap(safeGroup, since).stream()
                .map(row -> new BotInsightsVO.HeatmapCell(
                        (int) toLong(row, "weekday"), (int) toLong(row, "hour"), toLong(row, "count")))
                .toList();
        long[] hourTotals = new long[24];
        for (BotInsightsVO.HeatmapCell cell : heatmap) {
            if (cell.hour() >= 0 && cell.hour() < 24) {
                hourTotals[cell.hour()] += cell.count();
            }
        }
        int busiestHour = 0;
        long busiestCount = 0L;
        for (int h = 0; h < 24; h++) {
            if (hourTotals[h] > busiestCount) {
                busiestCount = hourTotals[h];
                busiestHour = h;
            }
        }

        List<BotInsightsVO.RankItem> senders = messageLogMapper.selectInsightTopSenders(safeGroup, since).stream()
                .map(row -> new BotInsightsVO.RankItem(toStr(row, "name"), toLong(row, "count")))
                .toList();

        Map<String, Long> typeMap = new LinkedHashMap<>();
        for (String t : List.of("text", "image", "record", "video", "face")) {
            typeMap.put(t, 0L);
        }
        for (Map<String, Object> row : messageLogMapper.selectInsightContentTypes(safeGroup, since)) {
            String type = toStr(row, "content_type");
            if (type == null || type.isBlank()) {
                type = "text";
            }
            typeMap.merge(type, toLong(row, "count"), Long::sum);
        }
        List<BotInsightsVO.ContentSlice> contentTypes = typeMap.entrySet().stream()
                .filter(e -> e.getValue() > 0)
                .map(e -> new BotInsightsVO.ContentSlice(e.getKey(), e.getValue()))
                .sorted(Comparator.comparingLong(BotInsightsVO.ContentSlice::count).reversed())
                .toList();

        BotInsightsVO.Summary summary = new BotInsightsVO.Summary(
                total, inbound, outbound, activeDays,
                busiestHour, busiestCount,
                senders.isEmpty() ? null : senders.get(0).name(),
                senders.isEmpty() ? 0L : senders.get(0).count(),
                toStr(summaryRow, "first_time"),
                toStr(summaryRow, "last_time"));

        return new BotInsightsVO(
                System.currentTimeMillis(),
                safeGroup,
                safeDays,
                summary,
                daily,
                heatmap,
                senders,
                contentTypes,
                decisionStats(safeGroup),
                groupOptions());
    }

    private BotInsightsVO.DecisionStats decisionStats(Long groupId) {
        List<BotDecisionTrace> traces = traceRecorder.recent(300, groupId, null, null);
        long replied = 0;
        long dryRun = 0;
        long silent = 0;
        long blocked = 0;
        long ignored = 0;
        long error = 0;
        long latencySum = 0;
        long latencyCount = 0;
        long tokens = 0;
        for (BotDecisionTrace trace : traces) {
            switch (trace.outcome() == null ? "" : trace.outcome()) {
                case "replied" -> replied++;
                case "dry_run" -> dryRun++;
                case "silent" -> silent++;
                case "blocked" -> blocked++;
                case "ignored", "disabled" -> ignored++;
                case "error", "failed" -> error++;
                default -> {
                }
            }
            if (trace.latencyMs() != null && trace.latencyMs() > 0) {
                latencySum += trace.latencyMs();
                latencyCount++;
            }
            if (trace.usage() != null && trace.usage().totalTokens() != null) {
                tokens += trace.usage().totalTokens();
            }
        }
        long avgLatency = latencyCount > 0 ? Math.round((double) latencySum / latencyCount) : 0L;
        return new BotInsightsVO.DecisionStats(
                traces.size(), replied, dryRun, silent, blocked, ignored, error, avgLatency, tokens);
    }

    private List<BotInsightsVO.GroupOption> groupOptions() {
        Map<Long, String> names = new HashMap<>();
        BotGroupProfileMapper mapper = profileMapperProvider.getIfAvailable();
        if (mapper != null) {
            try {
                List<BotGroupProfileEntity> rows = mapper.selectList(null);
                if (rows != null) {
                    for (BotGroupProfileEntity row : rows) {
                        if (row != null && row.getGroupId() != null && row.getGroupName() != null) {
                            names.put(row.getGroupId(), row.getGroupName());
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("洞察读取群档案失败: {}", e.getMessage());
            }
        }
        List<BotInsightsVO.GroupOption> options = new ArrayList<>();
        try {
            for (Map<String, Object> row : messageLogMapper.selectInsightGroups()) {
                long gid = toLong(row, "chat_id");
                if (gid > 0) {
                    options.add(new BotInsightsVO.GroupOption(gid, names.get(gid), toLong(row, "message_count")));
                }
            }
        } catch (Exception e) {
            log.warn("洞察读取群列表失败: {}", e.getMessage());
        }
        return options;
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
                return new BigDecimal(s.trim()).longValue();
            } catch (NumberFormatException ignored) {
                return 0L;
            }
        }
        return 0L;
    }

    private static String toStr(Map<String, Object> row, String key) {
        Object val = get(row, key);
        if (val == null) {
            return "";
        }
        if (val instanceof LocalDateTime time) {
            return time.format(DT);
        }
        if (val instanceof Timestamp ts) {
            return ts.toLocalDateTime().format(DT);
        }
        return String.valueOf(val);
    }
}
