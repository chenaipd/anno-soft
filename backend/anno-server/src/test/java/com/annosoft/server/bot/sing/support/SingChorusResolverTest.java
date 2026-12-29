package com.annosoft.server.bot.sing.support;

import com.annosoft.server.bot.music.client.NetEaseMusicClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;
import java.util.OptionalDouble;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SingChorusResolverTest {

    private static final String SAMPLE_LRC = """
            [00:15.00] 主歌第一句开始铺垫
            [00:22.00] 主歌第二句慢慢推进
            [00:30.00] 主歌第三句情绪上升
            [00:45.00] 主歌第四句准备进副歌
            [01:02.50] 副歌第一句高潮来临
            [01:07.00] 副歌第二句继续推进
            [01:11.50] 副歌第三句情感爆发
            [01:45.00] 副歌第一句高潮来临
            [01:49.50] 副歌第二句继续推进
            [01:54.00] 副歌第三句情感爆发
            """;

    @TempDir
    Path tempDir;

    @Test
    void platformHitSnapsToLyricAndCaches() {
        NetEaseMusicClient music = mock(NetEaseMusicClient.class);
        when(music.fetchLyric(1001L)).thenReturn(SAMPLE_LRC);
        when(music.fetchChorusStartSeconds(1001L)).thenReturn(OptionalDouble.of(61.8));
        ChromaChorusPicker chroma = mock(ChromaChorusPicker.class);
        ChorusLocationCache cache = new ChorusLocationCache(tempDir.resolve("chorus-cache.json"));
        SingChorusResolver resolver = new SingChorusResolver(music, cache, chroma);
        NetEaseMusicClient.MusicSong song = new NetEaseMusicClient.MusicSong(1001L, "测试曲", "歌手", 240_000L);

        SingChorusResolver.Resolution first = resolver.resolve(song, new byte[]{1, 2, 3}, 30);
        assertFalse(first.cacheHit());
        assertEquals(ChorusLocationCache.SOURCE_PLATFORM, first.source());
        // 61.8 吸附到 [01:02.50] - 0.35 = 62.15
        assertEquals(62.15, first.startSec(), 0.01);

        // 二次请求走缓存且不触发网络请求
        SingChorusResolver.Resolution second = resolver.resolve(song, new byte[]{1, 2, 3}, 30);
        assertTrue(second.cacheHit());
        assertEquals(62.15, second.startSec(), 0.01);
        assertTrue(second.elapsedMs() < 50);
        verify(music).fetchChorusStartSeconds(1001L);
        verify(chroma, never()).detect(any(), anyDouble());
    }

    @Test
    void earlyPlatformChorusCrossValidatesWithLrc() {
        NetEaseMusicClient music = mock(NetEaseMusicClient.class);
        when(music.fetchLyric(1002L)).thenReturn(SAMPLE_LRC);
        // 11s < 240s * 10% (24s)，触发 LRC 交叉验证
        when(music.fetchChorusStartSeconds(1002L)).thenReturn(OptionalDouble.of(11.0));
        ChromaChorusPicker chroma = mock(ChromaChorusPicker.class);
        ChorusLocationCache cache = new ChorusLocationCache(tempDir.resolve("chorus-cache.json"));
        SingChorusResolver resolver = new SingChorusResolver(music, cache, chroma);

        SingChorusResolver.Resolution res = resolver.resolve(
                new NetEaseMusicClient.MusicSong(1002L, "长曲", "歌手", 240_000L), new byte[]{1}, 30);
        assertEquals(ChorusLocationCache.SOURCE_LRC, res.source());
        assertEquals(62.15, res.startSec(), 0.01);
    }

    @Test
    void manualCacheReturnsExactWithoutSnappingAndNeverOverwritten() {
        NetEaseMusicClient music = mock(NetEaseMusicClient.class);
        ChromaChorusPicker chroma = mock(ChromaChorusPicker.class);
        ChorusLocationCache cache = new ChorusLocationCache(tempDir.resolve("chorus-cache.json"));
        String key = ChorusLocationCache.onlineKey("netease", 2001L);
        cache.putManual(key, 77.77);
        cache.putAuto(key, 10.0, ChorusLocationCache.SOURCE_PLATFORM);

        SingChorusResolver resolver = new SingChorusResolver(music, cache, chroma);
        SingChorusResolver.Resolution res = resolver.resolve(
                new NetEaseMusicClient.MusicSong(2001L, "人工纠偏曲", "歌手", 240_000L), new byte[]{1}, 30);

        assertTrue(res.cacheHit());
        assertEquals(ChorusLocationCache.SOURCE_MANUAL, res.source());
        assertEquals(77.77, res.startSec(), 0.01);
        verify(music, never()).fetchLyric(2001L);
        verify(music, never()).fetchChorusStartSeconds(2001L);
    }

    @Test
    void fallsBackToChromaAndThenFallbackWhenMissingScript() {
        NetEaseMusicClient music = mock(NetEaseMusicClient.class);
        when(music.fetchLyric(3001L)).thenReturn(null);
        when(music.fetchChorusStartSeconds(3001L)).thenReturn(OptionalDouble.empty());
        ChromaChorusPicker chroma = mock(ChromaChorusPicker.class);
        when(chroma.detect(any(), anyDouble())).thenReturn(Optional.of(new ChromaChorusPicker.Result(52.4, 210.0, "chroma_ssm")));
        ChorusLocationCache cache = new ChorusLocationCache(tempDir.resolve("chorus-cache.json"));
        SingChorusResolver resolver = new SingChorusResolver(music, cache, chroma);

        SingChorusResolver.Resolution res = resolver.resolve(
                new NetEaseMusicClient.MusicSong(3001L, "无歌词曲", "歌手", 210_000L),
                "FAKE-AUDIO".getBytes(StandardCharsets.UTF_8), 30);
        assertEquals(ChorusLocationCache.SOURCE_CHROMA, res.source());
        assertEquals(52.4, res.startSec(), 0.01);

        // 模拟脚本缺失：Chroma 返回空，静默降级 fallback（非有效音频时退到 30% = 60s）
        ChromaChorusPicker missingChroma = new ChromaChorusPicker(
                tempDir.resolve("no-python"), tempDir.resolve("no-script.py"), 5);
        SingChorusResolver degraded = new SingChorusResolver(
                music, new ChorusLocationCache(tempDir.resolve("chorus-cache-2.json")), missingChroma);
        SingChorusResolver.Resolution fallback = degraded.resolve(
                new NetEaseMusicClient.MusicSong(0L, "本地曲", "", 200_000L),
                "NOT-REAL-AUDIO".getBytes(StandardCharsets.UTF_8), 30);
        assertEquals(ChorusLocationCache.SOURCE_FALLBACK, fallback.source());
        assertEquals(60.0, fallback.startSec(), 0.01);
    }

    @Test
    void shortSongNeverExceedsDuration() {
        NetEaseMusicClient music = mock(NetEaseMusicClient.class);
        when(music.fetchLyric(4001L)).thenReturn(null);
        when(music.fetchChorusStartSeconds(4001L)).thenReturn(OptionalDouble.of(25.0));
        ChromaChorusPicker chroma = new ChromaChorusPicker(
                tempDir.resolve("no-python"), tempDir.resolve("no-script.py"), 5);
        SingChorusResolver resolver = new SingChorusResolver(
                music, new ChorusLocationCache(tempDir.resolve("chorus-cache-short.json")), chroma);

        SingChorusResolver.Resolution res = resolver.resolve(
                new NetEaseMusicClient.MusicSong(4001L, "短曲", "歌手", 35_000L), new byte[]{1}, 30);
        assertTrue(res.startSec() >= 0.0 && res.startSec() <= 4.5);
    }
}
