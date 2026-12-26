package com.annosoft.server.bot.sing.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LyricChorusPickerTest {

    @Test
    void picksFirstRepeatedFourLineBlock() {
        String lrc = """
                [00:00.00] 作词 : 某人
                [00:01.00] 第一句
                [00:05.00] 第二句
                [00:10.00] 第三句
                [00:15.00] 第四句
                [00:20.00] 过渡句
                [00:25.00] 副歌一
                [00:29.00] 副歌二
                [00:33.00] 副歌三
                [00:37.00] 副歌四
                [00:42.00] 尾声
                [00:50.00] 副歌一
                [00:54.00] 副歌二
                [00:58.00] 副歌三
                [01:02.00] 副歌四
                """;
        assertEquals(25, LyricChorusPicker.pickStartSecond(lrc, 180, 55));
    }

    @Test
    void ignoresPunctuationAndSpacingWhenMatching() {
        String lrc = """
                [00:00.00] Hello World
                [00:10.00] 我们一起唱
                [00:15.00] 这首歌
                [00:20.00] Hello， World！
                [00:25.00] 我们一起唱。
                [00:30.00] 这首歌
                """;
        assertEquals(0, LyricChorusPicker.pickStartSecond(lrc, 180, 55));
    }

    @Test
    void fallsBackToFirstNonMetadataLine() {
        String lrc = """
                [00:00.00] 作词 : 某人
                [00:00.00] 作曲 : 某人
                [00:01.00] 晴天 - 周杰伦 (Jay Chou)
                [00:29.00] 故事的小黄花
                [00:32.00] 从出生那年就飘着
                [00:36.00] 童年的荡秋千
                [00:39.00] 随记忆一直晃到现在
                """;
        assertEquals(29, LyricChorusPicker.pickStartSecond(lrc, 269, 55));
    }

    @Test
    void returnsZeroWhenLyricMissingOrUnparseable() {
        assertEquals(0, LyricChorusPicker.pickStartSecond(null, 200, 55));
        assertEquals(0, LyricChorusPicker.pickStartSecond("", 200, 55));
        assertEquals(0, LyricChorusPicker.pickStartSecond("没有时间标签的歌词", 200, 55));
        assertEquals(0, LyricChorusPicker.pickStartSecond("[00:10.00]", 200, 55));
    }

    @Test
    void clampsStartToSongDurationMinusClip() {
        String lrc = """
                [00:00.00] 开头
                [03:00.00] 重复句一
                [03:05.00] 重复句二
                [03:10.00] 重复句三
                [03:15.00] 重复句四
                [03:20.00] 重复句一
                [03:25.00] 重复句二
                [03:30.00] 重复句三
                [03:35.00] 重复句四
                """;
        assertEquals(210 - 55 - 1, LyricChorusPicker.pickStartSecond(lrc, 210, 55));
    }

    @Test
    void supportsMultipleTimestampsOnOneLine() {
        String lrc = """
                [00:00.00] 前奏
                [00:10.00][00:40.00] 同一句
                [00:14.00] 第二句
                [00:18.00] 第三句
                [00:22.00] 第四句
                [00:44.00] 第二句
                [00:48.00] 第三句
                [00:52.00] 第四句
                """;
        assertEquals(10, LyricChorusPicker.pickStartSecond(lrc, 180, 55));
    }
}
