package com.annosoft.server.bot.record.service;

import com.annosoft.rag.config.AnnoRagProperties;
import com.annosoft.server.bot.persona.persistence.BotAiPresetMapper;
import com.annosoft.server.bot.record.persistence.BotMessageLogEntity;
import com.annosoft.server.bot.record.persistence.BotMessageLogMapper;
import com.annosoft.server.bot.record.vo.BotMessageLogVO;
import com.annosoft.server.bot.record.vo.BotMetricsVO;
import com.annosoft.server.bot.record.vo.PageVO;
import com.annosoft.server.knowledge.persistence.KnowledgeDocEntity;
import com.annosoft.server.knowledge.persistence.KnowledgeDocMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 机器人运营统计与消息审计只读服务。
 * 依赖 MyBatis Mapper，仅在 anno.mybatis.enabled=true 时装配；
 * 可选依赖（KnowledgeDocMapper / BotAiPresetMapper / AnnoRagProperties）均通过 ObjectProvider 容错。
 */
@Slf4j
@Service
@ConditionalOnProperty(prefix = "anno.mybatis", name = "enabled", havingValue = "true")
public class BotOpsService {

    private final BotMessageLogMapper messageLogMapper;
    private final ObjectProvider<KnowledgeDocMapper> knowledgeDocMapperProvider;
    private final ObjectProvider<BotAiPresetMapper> presetMapperProvider;
    private final ObjectProvider<AnnoRagProperties> ragPropertiesProvider;
    private final Environment environment;

    public BotOpsService(BotMessageLogMapper messageLogMapper,
                         ObjectProvider<KnowledgeDocMapper> knowledgeDocMapperProvider,
                         ObjectProvider<BotAiPresetMapper> presetMapperProvider,
                         ObjectProvider<AnnoRagProperties> ragPropertiesProvider,
                         Environment environment) {
        this.messageLogMapper = messageLogMapper;
        this.knowledgeDocMapperProvider = knowledgeDocMapperProvider;
        this.presetMapperProvider = presetMapperProvider;
        this.ragPropertiesProvider = ragPropertiesProvider;
        this.environment = environment;
    }

    public BotMetricsVO getMetrics(int days) {
        int clampedDays = Math.clamp(days, 1, 365);
        LocalDateTime since = LocalDate.now().minusDays(clampedDays - 1L).atStartOfDay();

        Map<String, Object> summaryRow = messageLogMapper.selectSummarySince(since);
        long totalMessages = toLong(summaryRow, "total_messages");
        long inboundOk = toLong(summaryRow, "inbound_ok");
        long outboundOk = toLong(summaryRow, "outbound_ok");
        long outboundFailed = toLong(summaryRow, "outbound_failed");
        long limitedCount = toLong(summaryRow, "limited_count");
        long dryRunCount = toLong(summaryRow, "dry_run_count");
        long visionDescribedCount = toLong(summaryRow, "vision_described_count");
        long groupMessages = toLong(summaryRow, "group_messages");
        long privateMessages = toLong(summaryRow, "private_messages");

        long outboundTotal = outboundOk + outboundFailed;
        double failureRate = outboundTotal == 0
                ? 0.0
                : BigDecimal.valueOf(outboundFailed * 100.0 / outboundTotal)
                .setScale(2, RoundingMode.HALF_UP)
                .doubleValue();

        long[] knowledgeStats = loadKnowledgeStats();
        long presetCount = loadPresetCount();
        AnnoRagProperties ragProps = ragPropertiesProvider.getIfAvailable();
        boolean ragStoreReady = isRagStoreReady(ragProps);
        String embeddingModel = environment.getProperty("spring.ai.openai.embedding.options.model", "");

        BotMetricsVO.Summary summary = new BotMetricsVO.Summary(
                totalMessages, inboundOk, outboundOk, outboundFailed,
                limitedCount, dryRunCount, failureRate, visionDescribedCount,
                groupMessages, privateMessages,
                knowledgeStats[0], knowledgeStats[1], presetCount,
                ragStoreReady, embeddingModel
        );

        List<BotMetricsVO.DailyTrendPoint> dailyTrend = messageLogMapper.selectDailyTrendSince(since).stream()
                .map(row -> new BotMetricsVO.DailyTrendPoint(
                        toStr(row, "day"),
                        toLong(row, "inbound"),
                        toLong(row, "outbound_ok"),
                        toLong(row, "outbound_failed")))
                .toList();

        Map<Integer, Long> hourCounts = new HashMap<>();
        for (Map<String, Object> row : messageLogMapper.selectHourlyDistributionSince(since)) {
            hourCounts.put((int) toLong(row, "hour"), toLong(row, "count"));
        }
        List<BotMetricsVO.HourlyPoint> hourlyDistribution = new ArrayList<>(24);
        for (int h = 0; h < 24; h++) {
            hourlyDistribution.add(new BotMetricsVO.HourlyPoint(h, hourCounts.getOrDefault(h, 0L)));
        }

        List<BotMetricsVO.StatusSlice> statusBreakdown = messageLogMapper.selectStatusBreakdownSince(since).stream()
                .map(row -> new BotMetricsVO.StatusSlice(
                        toStr(row, "status"),
                        toStr(row, "direction"),
                        toLong(row, "count")))
                .toList();

        List<BotMetricsVO.SessionSlice> sessionBreakdown = messageLogMapper.selectSessionBreakdownSince(since).stream()
                .map(row -> new BotMetricsVO.SessionSlice(
                        toStr(row, "session_type"),
                        toLong(row, "count")))
                .toList();

        return new BotMetricsVO(summary, dailyTrend, hourlyDistribution, statusBreakdown, sessionBreakdown);
    }

    public PageVO<BotMessageLogVO> pageMessages(int page,
                                                int size,
                                                String sessionType,
                                                String direction,
                                                String status,
                                                String keyword,
                                                Boolean hasImageDesc,
                                                LocalDateTime startTime,
                                                LocalDateTime endTime,
                                                boolean masked) {
        int safePage = Math.clamp(page, 1, 10_000);
        int safeSize = Math.clamp(size, 1, 100);

        LambdaQueryWrapper<BotMessageLogEntity> query = new LambdaQueryWrapper<>();
        if (hasText(sessionType)) {
            query.eq(BotMessageLogEntity::getSessionType, sessionType.trim());
        }
        if (hasText(direction)) {
            query.eq(BotMessageLogEntity::getDirection, direction.trim());
        }
        if (hasText(status)) {
            query.eq(BotMessageLogEntity::getStatus, status.trim());
        }
        if (hasText(keyword)) {
            String kw = keyword.trim();
            query.and(w -> w.like(BotMessageLogEntity::getContent, kw)
                    .or()
                    .like(BotMessageLogEntity::getImageDesc, kw));
        }
        if (Boolean.TRUE.equals(hasImageDesc)) {
            query.isNotNull(BotMessageLogEntity::getImageDesc)
                    .ne(BotMessageLogEntity::getImageDesc, "");
        } else if (Boolean.FALSE.equals(hasImageDesc)) {
            query.and(w -> w.isNull(BotMessageLogEntity::getImageDesc)
                    .or()
                    .eq(BotMessageLogEntity::getImageDesc, ""));
        }
        if (startTime != null) {
            query.ge(BotMessageLogEntity::getMessageTime, startTime);
        }
        if (endTime != null) {
            query.le(BotMessageLogEntity::getMessageTime, endTime);
        }
        query.orderByDesc(BotMessageLogEntity::getMessageTime, BotMessageLogEntity::getId);

        Page<BotMessageLogEntity> result = messageLogMapper.selectPage(new Page<>(safePage, safeSize), query);
        List<BotMessageLogVO> records = result.getRecords().stream()
                .map(entity -> BotMessageLogVO.from(entity, masked))
                .toList();
        return new PageVO<>(result.getTotal(), result.getCurrent(), result.getSize(), records);
    }

    private long[] loadKnowledgeStats() {
        KnowledgeDocMapper mapper = knowledgeDocMapperProvider.getIfAvailable();
        if (mapper == null) {
            return new long[]{0L, 0L};
        }
        try {
            List<KnowledgeDocEntity> docs = mapper.selectList(
                    new QueryWrapper<KnowledgeDocEntity>().select("chunk_count"));
            long chunks = 0L;
            for (KnowledgeDocEntity doc : docs) {
                if (doc != null && doc.getChunkCount() != null) {
                    chunks += doc.getChunkCount();
                }
            }
            return new long[]{docs.size(), chunks};
        } catch (Exception e) {
            log.warn("读取 knowledge_doc 统计失败，回退 0: {}", e.getMessage());
            return new long[]{0L, 0L};
        }
    }

    private long loadPresetCount() {
        BotAiPresetMapper mapper = presetMapperProvider.getIfAvailable();
        if (mapper == null) {
            return 0L;
        }
        try {
            Long count = mapper.selectCount(null);
            return count == null ? 0L : count;
        } catch (Exception e) {
            log.warn("读取 bot_ai_preset 统计失败，回退 0: {}", e.getMessage());
            return 0L;
        }
    }

    static boolean isRagStoreReady(AnnoRagProperties ragProps) {
        if (ragProps == null || !ragProps.enabled() || ragProps.storePath() == null || ragProps.storePath().isBlank()) {
            return false;
        }
        return Files.isRegularFile(Path.of(ragProps.storePath()));
    }

    private static long toLong(Map<String, Object> row, String key) {
        if (row == null) {
            return 0L;
        }
        Object val = row.get(key);
        if (val == null) {
            val = row.get(key.toUpperCase());
        }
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
        if (row == null) {
            return "";
        }
        Object val = row.get(key);
        if (val == null) {
            val = row.get(key.toUpperCase());
        }
        return val == null ? "" : String.valueOf(val);
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}
