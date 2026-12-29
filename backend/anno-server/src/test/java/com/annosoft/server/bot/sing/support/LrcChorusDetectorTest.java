package com.annosoft.server.bot.sing.support;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.OptionalDouble;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LrcChorusDetectorTest {

    @Test
    void parsesBilingualAndFiltersMetadata() {
        String lrc = """
                [00:00.00] 作词 : 测试人
                [00:01.00] Composed by Someone
                [00:10.00] 君が好きだと叫びたい
                [00:10.05] 好想大声说喜欢你
                [00:15.00][01:15.00] 明日を変えてみよう
                """;
        List<LrcChorusDetector.LyricLine> lines = LrcChorusDetector.parseLrc(lrc);
        assertEquals(3, lines.size());
        assertEquals(10.0, lines.get(0).timeSec(), 0.01);
        assertEquals("君が好きだと叫びたい", lines.get(0).rawText());
        assertEquals(15.0, lines.get(1).timeSec(), 0.01);
        assertEquals(75.0, lines.get(2).timeSec(), 0.01);
    }

    @Test
    void detectsRepeatedChorusWithFuzzyMatchAndPositionWeight() {
        String lrc = """
                [00:05.00] 前奏重复句一测试
                [00:08.00] 前奏重复句二测试
                [00:11.00] 前奏重复句三测试
                [00:14.00] 前奏重复句一测试
                [00:17.00] 前奏重复句二测试
                [00:20.00] 前奏重复句三测试
                [00:35.00] 主歌第一句展开描写
                [00:40.00] 主歌第二句铺垫情绪
                [01:00.00] 穿过漫长黑夜奔向清晨的光
                [01:04.00] 哪怕风雪再大也绝不放开手
                [01:08.00] 听见远方钟声回荡在心底
                [01:40.00] 穿过漫长黑夜奔向清晨的光啊
                [01:44.00] 哪怕风雪再大也绝不放开手吧
                [01:48.00] 听见远方钟声回荡在心底呀
                """;
        List<LrcChorusDetector.LyricLine> lines = LrcChorusDetector.parseLrc(lrc);
        OptionalDouble chorus = LrcChorusDetector.detectChorusStart(lines, 240.0, 30.0);
        assertTrue(chorus.isPresent());
        // 落在 20%~60% 区间（60/240=25%）的副歌优先于 5s 处的低权重重复段
        assertEquals(60.0, chorus.getAsDouble(), 0.01);
    }

    @Test
    void snapsToNearestLyricLineWithLeadIn() {
        List<LrcChorusDetector.LyricLine> lines = LrcChorusDetector.parseLrc("""
                [00:58.20] 前一句歌词
                [01:02.50] 副歌第一句开始
                [01:07.00] 副歌第二句
                """);
        // 61.0 距离 62.5 为 1.5s（<= 3.5s），吸附到 62.5 - 0.35 = 62.15
        assertEquals(62.15, LrcChorusDetector.snapToLyricStart(61.0, lines), 0.01);
        // 超出 ±3.5s 范围则保持原值
        assertEquals(40.0, LrcChorusDetector.snapToLyricStart(40.0, lines), 0.01);
        // 开头附近不小于 0
        List<LrcChorusDetector.LyricLine> early = LrcChorusDetector.parseLrc("[00:00.20] 开场句歌词");
        assertEquals(0.0, LrcChorusDetector.snapToLyricStart(0.5, early), 0.01);
    }
}
