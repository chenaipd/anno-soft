package com.annosoft.server.bot.sing.service;

import com.annosoft.common.exception.BusinessException;
import com.annosoft.server.bot.music.client.NetEaseMusicClient;
import com.annosoft.server.bot.sing.client.SingServiceClient;
import com.annosoft.server.bot.sing.config.BotSingProperties;
import com.annosoft.server.bot.sing.config.BotSingSettings;
import com.annosoft.server.bot.sing.vo.SingStudioVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.ObjectProvider;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SingStudioServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void optionsReportsDisabledWhenModuleOff() {
        SingStudioService service = service(false, "", null, null, null);

        SingStudioVO.Options options = service.options();

        assertFalse(options.enabled());
        assertFalse(options.configured());
        assertFalse(options.online());
        assertEquals("hotaru_sing", options.voiceId());
    }

    @Test
    void searchMapsNetEaseResultsAndRejectsBlankQuery() {
        NetEaseMusicClient musicClient = mock(NetEaseMusicClient.class);
        when(musicClient.searchTop(eq("晴天 周杰伦"), anyInt())).thenReturn(List.of(
                new NetEaseMusicClient.MusicSong(1L, "晴天", "周杰伦", 269_000L)));
        SingStudioService service = service(true, "", null, null, musicClient);

        SingStudioVO.SearchResult result = service.search("  晴天 周杰伦 ");

        assertEquals("晴天 周杰伦", result.query());
        assertEquals(1, result.songs().size());
        assertEquals(1L, result.songs().get(0).id());
        assertEquals(269_000L, result.songs().get(0).durationMs());
        assertThrows(BusinessException.class, () -> service.search("   "));
    }

    @Test
    void generateSavesFileHistoryAndServesAudio() throws Exception {
        NetEaseMusicClient musicClient = mock(NetEaseMusicClient.class);
        SingCoverService cover = mock(SingCoverService.class);
        byte[] audio = "COVER-MP3-BYTES".getBytes();
        when(cover.isReady()).thenReturn(true);
        when(cover.generate(any(), eq("hotaru_sing"), eq(12.5), eq(20), eq(45))).thenReturn(
                new SingCoverService.CoverResult(audio, "hotaru_sing", 12.5, 20, 45, 1500, 1200, null, null));
        SingStudioService service = service(true, "http://192.168.1.10:9881", cover, null, musicClient);

        SingStudioVO.CoverItem item = service.generate(new SingStudioVO.GenerateRequest(
                100L, "测试歌", "歌手", 200_000L, "hotaru_sing", 12.5, 20, 45));

        assertEquals("测试歌", item.title());
        assertEquals("hotaru_sing", item.voiceId());
        assertEquals(12.5, item.startSec(), 0.01);
        assertEquals(20, item.durationSec());
        assertEquals(45, item.diffusionSteps());
        assertEquals(audio.length, item.sizeBytes());
        assertEquals(1500, item.elapsedMs());
        assertTrue(item.url().startsWith("/api/bot/sing/audio/"));
        Path saved = tempDir.resolve("studio").resolve(item.fileName());
        assertTrue(Files.isRegularFile(saved));

        SingStudioVO.History history = service.history();
        assertEquals(1, history.items().size());
        assertEquals(item.fileName(), history.items().get(0).fileName());
        assertEquals(100L, history.items().get(0).songId());

        SingStudioVO.LoadedAudio loaded = service.loadAudio(item.fileName());
        assertArrayEquals(audio, loaded.bytes());
        assertEquals("audio/mpeg", loaded.mimeType());
    }

    @Test
    void generateRejectsInvalidParamsAndUnconfiguredService() {
        NetEaseMusicClient musicClient = mock(NetEaseMusicClient.class);
        SingCoverService notReady = mock(SingCoverService.class);
        when(notReady.isReady()).thenReturn(false);
        SingStudioService unconfigured = service(true, "", notReady, null, musicClient);
        assertThrows(BusinessException.class, () -> unconfigured.generate(
                new SingStudioVO.GenerateRequest(100L, "歌", "手", 0L, null, null, null, null)));

        SingCoverService ready = mock(SingCoverService.class);
        when(ready.isReady()).thenReturn(true);
        SingStudioService service = service(true, "http://192.168.1.10:9881", ready, null, musicClient);
        assertThrows(BusinessException.class, () -> service.generate(null));
        assertThrows(BusinessException.class, () -> service.generate(
                new SingStudioVO.GenerateRequest(null, "歌", "手", 0L, null, null, null, null)));
        assertThrows(BusinessException.class, () -> service.generate(
                new SingStudioVO.GenerateRequest(100L, "歌", "手", 0L, "../evil", null, null, null)));
        assertThrows(BusinessException.class, () -> service.generate(
                new SingStudioVO.GenerateRequest(100L, "歌", "手", 0L, null, -1.0, null, null)));
        assertThrows(BusinessException.class, () -> service.generate(
                new SingStudioVO.GenerateRequest(100L, "歌", "手", 0L, null, null, 4, null)));
        assertThrows(BusinessException.class, () -> service.generate(
                new SingStudioVO.GenerateRequest(100L, "歌", "手", 0L, null, null, 61, null)));
        assertThrows(BusinessException.class, () -> service.generate(
                new SingStudioVO.GenerateRequest(100L, "歌", "手", 0L, null, null, null, 51)));
    }

    @Test
    void loadAudioRejectsTraversalAndMissingFile() {
        SingStudioService service = service(true, "", null, null, null);
        assertThrows(BusinessException.class, () -> service.loadAudio("../secret.mp3"));
        assertThrows(BusinessException.class, () -> service.loadAudio("missing.mp3"));
    }

    private SingStudioService service(boolean enabled, String baseUrl, SingCoverService cover,
                                      SingServiceClient client, NetEaseMusicClient musicClient) {
        BotSingSettings settings = new BotSingSettings(new BotSingProperties(
                enabled, baseUrl, "tok", "hotaru_sing", 3, 30, 45, 300_000, tempDir.toString()));
        @SuppressWarnings("unchecked")
        ObjectProvider<SingCoverService> coverProvider = mock(ObjectProvider.class);
        when(coverProvider.getIfAvailable()).thenReturn(cover);
        @SuppressWarnings("unchecked")
        ObjectProvider<SingServiceClient> clientProvider = mock(ObjectProvider.class);
        when(clientProvider.getIfAvailable()).thenReturn(client);
        NetEaseMusicClient clientToUse = musicClient != null ? musicClient : mock(NetEaseMusicClient.class);
        return new SingStudioService(settings, coverProvider, clientProvider, clientToUse);
    }
}
