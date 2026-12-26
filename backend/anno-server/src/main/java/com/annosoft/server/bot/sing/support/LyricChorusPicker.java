package com.annosoft.server.bot.sing.support;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从网易云 LRC 歌词里挑副歌起点（纯函数，无状态）：副歌的特征是同一段连续歌词会重复出现，
 * 按窗口 4→3→2 行从大到小找最早出现且至少出现 2 次的连续行块，取其首次出现时间；
 * 找不到重复段时回退到第一句非制作信息歌词；都找不到返回 0。
 * 起点再按时长裁剪：不超过「总时长 - 截取时长 - 1s」，避免截出空白尾巴。
 * 歌词携带的时间戳只用于定位，真正截哪一段由台式机服务用 ffmpeg 按 start_sec/duration_sec 完成。
 */
public final class LyricChorusPicker {

    /**
     * LRC 时间标签 [mm:ss] / [mm:ss.xx] / [mm:ss:xx]（一行可有多个标签）
     */
    private static final Pattern TIMESTAMP = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]");

    /**
     * 制作信息行（作词/作曲/编曲/制作人 等），不参与首句回退，避免把开场前 20 秒的制作名单当成演唱起点
     */
    private static final Pattern METADATA = Pattern.compile(
            "^(作词|作曲|编曲|制作人|词\\s*[:：]|曲\\s*[:：]|编曲\\s*[:：]|录音|混音|吉他|贝斯|鼓|合声|监制|发行|出品|母带|企划|OP\\s*[:：]|SP\\s*[:：])",
            Pattern.CASE_INSENSITIVE);

    /**
     * 副歌检测窗口：先找 4 行重复块，再退到 3 行、2 行
     */
    private static final int[] CHORUS_WINDOWS = {4, 3, 2};

    /**
     * 重复块至少出现次数
     */
    private static final int MIN_REPEATS = 2;

    private LyricChorusPicker() {
    }

    private record Line(int second, String text, String normalized) {
    }

    /**
     * 选取副歌起点（秒）
     *
     * @param lrc             LRC 歌词文本（null/空返回 0）
     * @param durationSeconds 歌曲总时长（秒，未知传 0 表示不裁剪）
     * @param clipSeconds     计划截取的时长（秒）
     * @return 非负整数秒
     */
    public static int pickStartSecond(String lrc, int durationSeconds, int clipSeconds) {
        List<Line> lines = parse(lrc);
        if (lines.isEmpty()) {
            return 0;
        }
        int start = findRepeatedBlockStart(lines);
        if (start < 0) {
            start = findFirstLyricStart(lines);
        }
        if (start < 0) {
            start = 0;
        }
        if (durationSeconds > 0 && clipSeconds > 0) {
            int maxStart = Math.max(0, durationSeconds - clipSeconds - 1);
            start = Math.min(start, maxStart);
        }
        return Math.max(0, start);
    }

    private static List<Line> parse(String lrc) {
        List<Line> lines = new ArrayList<>();
        if (lrc == null || lrc.isBlank()) {
            return lines;
        }
        for (String raw : lrc.split("\\R")) {
            Matcher matcher = TIMESTAMP.matcher(raw);
            List<Integer> seconds = new ArrayList<>();
            while (matcher.find()) {
                int min = Integer.parseInt(matcher.group(1));
                int sec = Integer.parseInt(matcher.group(2));
                seconds.add(min * 60 + sec);
            }
            if (seconds.isEmpty()) {
                continue;
            }
            String text = TIMESTAMP.matcher(raw).replaceAll("").strip();
            if (text.isEmpty()) {
                continue;
            }
            String normalized = normalize(text);
            if (normalized.isEmpty()) {
                continue;
            }
            for (int second : seconds) {
                lines.add(new Line(second, text, normalized));
            }
        }
        lines.sort(Comparator.comparingInt(Line::second));
        return lines;
    }

    /**
     * 仅保留字母/数字/CJK 字符并小写（忽略空格与标点差异，容忍歌词行的排版差异）
     */
    private static String normalize(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        text.codePoints().filter(Character::isLetterOrDigit).forEach(sb::appendCodePoint);
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    private static int findRepeatedBlockStart(List<Line> lines) {
        int n = lines.size();
        for (int window : CHORUS_WINDOWS) {
            if (n < window) {
                continue;
            }
            for (int i = 0; i <= n - window; i++) {
                String key = blockKey(lines, i, window);
                int count = 0;
                for (int j = 0; j <= n - window; j++) {
                    if (blockKey(lines, j, window).equals(key)) {
                        count++;
                    }
                }
                if (count >= MIN_REPEATS) {
                    return lines.get(i).second();
                }
            }
        }
        return -1;
    }

    private static String blockKey(List<Line> lines, int start, int window) {
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < window; k++) {
            if (k > 0) {
                sb.append('\u0001');
            }
            sb.append(lines.get(start + k).normalized());
        }
        return sb.toString();
    }

    private static int findFirstLyricStart(List<Line> lines) {
        for (Line line : lines) {
            if (isMetadata(line.text())) {
                continue;
            }
            return line.second();
        }
        return -1;
    }

    private static boolean isMetadata(String text) {
        return METADATA.matcher(text).find() || text.contains(" - ");
    }
}
