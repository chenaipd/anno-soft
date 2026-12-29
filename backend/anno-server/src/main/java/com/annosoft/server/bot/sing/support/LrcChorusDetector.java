package com.annosoft.server.bot.sing.support;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 纯 Java LRC 副歌定位与句首吸附器（零第三方依赖）：
 * <ol>
 *   <li>{@link #parseLrc(String)}：展开压缩时间戳、过滤制作人信息、双语同时间戳（&lt; 0.15s）去重；</li>
 *   <li>{@link #detectChorusStart(List, double, double)}：字符 Bigram Dice 相似度（≥ 0.80）+
 *       3 句滑窗重复度 + 20%~60% 位置加权，定位最核心重复副歌首句；</li>
 *   <li>{@link #snapToLyricStart(double, List)}：将任意上游起点吸附到 ±3.5s 内最近歌词句首，
 *       并提前 0.35s 保留自然吸气与起拍，避免硬切吞字。</li>
 * </ol>
 */
public final class LrcChorusDetector {

    private static final Pattern TIME_TAG_PATTERN =
            Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]");

    private static final Pattern META_LINE_PATTERN = Pattern.compile(
            "(作词|作曲|编曲|混音|制作|演唱|录音|监制|发行|出品|母带|企划|词\\s*[:：]|曲\\s*[:：]|OP\\s*[:：]|SP\\s*[:：]|Lyrics|Composed|Arranged|Produced)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern NOISE_CHAR_PATTERN =
            Pattern.compile("[\\s\\p{P}\\p{S}（）()【】\\[\\]「」『』]");

    private static final double BILINGUAL_DEDUP_SEC = 0.15;
    private static final double SIMILARITY_THRESHOLD = 0.80;
    private static final double SNAP_WINDOW_SEC = 3.5;
    private static final double SNAP_LEAD_IN_SEC = 0.35;

    private LrcChorusDetector() {
    }

    public record LyricLine(double timeSec, String rawText, String normalized) {
    }

    /**
     * 解析并清洗 LRC：展开压缩时间戳、过滤制作人信息、双语同时间戳去重
     */
    public static List<LyricLine> parseLrc(String lrcContent) {
        if (lrcContent == null || lrcContent.isBlank()) {
            return List.of();
        }
        List<LyricLine> rawList = new ArrayList<>();
        String[] lines = lrcContent.split("\\r?\\n");

        for (String line : lines) {
            Matcher m = TIME_TAG_PATTERN.matcher(line);
            List<Double> timestamps = new ArrayList<>();
            int lastEnd = 0;
            while (m.find()) {
                int min = Integer.parseInt(m.group(1));
                int sec = Integer.parseInt(m.group(2));
                String fracStr = m.group(3);
                double frac = 0.0;
                if (fracStr != null) {
                    frac = Double.parseDouble("0." + fracStr);
                }
                timestamps.add(min * 60.0 + sec + frac);
                lastEnd = m.end();
            }
            if (timestamps.isEmpty()) {
                continue;
            }

            String text = line.substring(lastEnd).trim();
            if (text.isEmpty() || META_LINE_PATTERN.matcher(text).find()) {
                continue;
            }

            String norm = NOISE_CHAR_PATTERN.matcher(text).replaceAll("").toLowerCase(Locale.ROOT);
            if (norm.length() < 2) {
                continue;
            }

            for (double ts : timestamps) {
                rawList.add(new LyricLine(ts, text, norm));
            }
        }

        rawList.sort(Comparator.comparingDouble(LyricLine::timeSec));

        // 双语歌词去重：间隔 < 0.15s 视为同一句的翻译行，只保留首行原文
        List<LyricLine> deduped = new ArrayList<>(rawList.size());
        for (LyricLine item : rawList) {
            if (!deduped.isEmpty()
                    && Math.abs(item.timeSec() - deduped.get(deduped.size() - 1).timeSec()) < BILINGUAL_DEDUP_SEC) {
                continue;
            }
            deduped.add(item);
        }
        return deduped;
    }

    /**
     * 基于 3 句滑窗重复度定位副歌起点；未找到明显重复返回 OptionalDouble.empty()
     */
    public static OptionalDouble detectChorusStart(List<LyricLine> lines, double totalDurationSec,
                                                   double targetDurationSec) {
        if (lines == null || lines.size() < 8) {
            return OptionalDouble.empty();
        }
        int n = lines.size();
        int[] repeatCount = new int[n];

        for (int i = 0; i < n; i++) {
            String ni = lines.get(i).normalized();
            if (ni.length() < 4) {
                continue;
            }
            int cnt = 0;
            for (int j = 0; j < n; j++) {
                if (i == j) {
                    continue;
                }
                if (diceSimilarity(ni, lines.get(j).normalized()) >= SIMILARITY_THRESHOLD) {
                    cnt++;
                }
            }
            repeatCount[i] = cnt;
        }

        int window = 3;
        double maxValidStart = totalDurationSec > 0
                ? Math.max(0.0, totalDurationSec - Math.max(15.0, targetDurationSec * 0.75))
                : Double.MAX_VALUE;
        double bestScore = 0.0;
        double bestTime = -1.0;

        for (int i = 0; i <= n - window; i++) {
            double startSec = lines.get(i).timeSec();
            if (startSec > maxValidStart) {
                continue;
            }

            int windowRepeats = 0;
            int repeatedLines = 0;
            for (int k = 0; k < window; k++) {
                int r = repeatCount[i + k];
                if (r > 0) {
                    windowRepeats += r;
                    repeatedLines++;
                }
            }
            // 至少连续窗口内有 2 句在全曲出现过重复
            if (repeatedLines < 2) {
                continue;
            }

            // 位置加权：优先选择落在全曲 20% ~ 60% 区间的第一段完整副歌
            double ratio = totalDurationSec > 0 ? (startSec / totalDurationSec) : 0.35;
            double posWeight = (ratio >= 0.20 && ratio <= 0.60) ? 1.35 : (ratio < 0.12 ? 0.65 : 1.0);
            double score = windowRepeats * posWeight;

            if (score > bestScore) {
                bestScore = score;
                bestTime = startSec;
            }
        }

        return bestTime >= 0 ? OptionalDouble.of(bestTime) : OptionalDouble.empty();
    }

    /**
     * 边界吸附：在 rawStartSec ±3.5s 内吸附到最近歌词句首，并提前 0.35s 保留吸气与乐器起拍
     */
    public static double snapToLyricStart(double rawStartSec, List<LyricLine> lines) {
        if (lines == null || lines.isEmpty()) {
            return round2(Math.max(0.0, rawStartSec));
        }
        LyricLine nearest = null;
        double minDiff = SNAP_WINDOW_SEC;
        for (LyricLine line : lines) {
            double diff = Math.abs(line.timeSec() - rawStartSec);
            if (diff <= minDiff) {
                minDiff = diff;
                nearest = line;
            }
        }
        if (nearest != null) {
            return round2(Math.max(0.0, nearest.timeSec() - SNAP_LEAD_IN_SEC));
        }
        return round2(Math.max(0.0, rawStartSec));
    }

    static double diceSimilarity(String a, String b) {
        if (a.equals(b)) {
            return 1.0;
        }
        if (a.length() < 2 || b.length() < 2) {
            return 0.0;
        }
        Set<String> setA = bigrams(a);
        Set<String> setB = bigrams(b);
        int inter = 0;
        for (String g : setA) {
            if (setB.contains(g)) {
                inter++;
            }
        }
        return (2.0 * inter) / (setA.size() + setB.size());
    }

    private static Set<String> bigrams(String s) {
        Set<String> set = new HashSet<>(s.length());
        for (int i = 0; i < s.length() - 1; i++) {
            set.add(s.substring(i, i + 2));
        }
        return set;
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
