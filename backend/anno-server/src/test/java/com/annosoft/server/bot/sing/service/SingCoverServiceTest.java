package com.annosoft.server.bot.sing.service;

import com.annosoft.server.bot.music.client.NetEaseMusicClient;
import com.annosoft.server.bot.sing.client.SingServiceClient;
import com.annosoft.server.bot.sing.config.BotSingProperties;
import com.annosoft.server.bot.sing.config.BotSingSettings;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SingCoverServiceTest {

    private static final String CHORUS_LRC = """
            [00:00.00] 作词 : 某人
            [00:05.00] 第一句
            [00:10.00] 第二句
            [00:15.00] 第三句
            [00:20.00] 第四句
            [00:25.00] 副歌一
            [00:29.00] 副歌二
            [00:33.00] 副歌三
            [00:37.00] 副歌四
            [00:50.00] 副歌一
            [00:54.00] 副歌二
            [00:58.00] 副歌三
            [01:02.00] 副歌四
            """;

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void generatePicksChorusAndSendsExpectedParams() throws IOException {
        AtomicReference<String> capturedBody = new AtomicReference<>();
        byte[] cover = "COVER-MP3".getBytes(StandardCharsets.UTF_8);
        startServer(false, 200, null, capturedBody, cover);
        NetEaseMusicClient musicClient = mock(NetEaseMusicClient.class);
        when(musicClient.fetchLyric(100L)).thenReturn(CHORUS_LRC);
        when(musicClient.downloadAudio(100L)).thenReturn("SOURCE".getBytes(StandardCharsets.UTF_8));
        SingCoverService service = service(musicClient);

        SingCoverService.CoverResult result = service.generate(
                new NetEaseMusicClient.MusicSong(100L, "测试歌", "歌手", 200_000L), null, null, null, null);

        assertTrue(result.ok());
        assertEquals("ying", result.voiceId());
        assertEquals(25, result.startSec());
        assertEquals(55, result.durationSec());
        assertEquals(30, result.diffusionSteps());
        assertEquals(1234, result.serverElapsedMs());
        String body = capturedBody.get();
        assertTrue(body.contains("name=\"start_sec\"") && body.contains("25"));
        assertTrue(body.contains("name=\"duration_sec\"") && body.contains("55"));
        assertTrue(body.contains("name=\"diffusion_steps\"") && body.contains("30"));
        assertTrue(body.contains("name=\"voice_id\"") && body.contains("ying"));
        assertTrue(body.contains("name=\"audio\"; filename=\"input.mp3\""));
    }

    @Test
    void explicitStartAndVoiceSkipLyricLookup() throws IOException {
        startServer(false, 200, null, new AtomicReference<>(), "COVER".getBytes(StandardCharsets.UTF_8));
        NetEaseMusicClient musicClient = mock(NetEaseMusicClient.class);
        when(musicClient.downloadAudio(100L)).thenReturn("SOURCE".getBytes(StandardCharsets.UTF_8));
        SingCoverService service = service(musicClient);

        SingCoverService.CoverResult result = service.generate(
                new NetEaseMusicClient.MusicSong(100L, "测试歌", "歌手", 0L), "demo", 12, 20, 20);

        assertTrue(result.ok());
        assertEquals("demo", result.voiceId());
        assertEquals(12, result.startSec());
        assertEquals(20, result.durationSec());
        assertEquals(20, result.diffusionSteps());
        verify(musicClient, never()).fetchLyric(100L);
    }

    @Test
    void busyHealthFailsWithoutCallingSing() throws IOException {
        startServer(true, 200, null, new AtomicReference<>(), new byte[0]);
        NetEaseMusicClient musicClient = mock(NetEaseMusicClient.class);
        SingCoverService service = service(musicClient);

        SingCoverService.CoverResult result = service.generate(
                new NetEaseMusicClient.MusicSong(100L, "测试歌", "歌手", 200_000L), null, null, null, null);

        assertFalse(result.ok());
        assertEquals("busy", result.errorCode());
        verify(musicClient, never()).downloadAudio(100L);
    }

    @Test
    void missingSourceAudioFailsWithNoAudio() throws IOException {
        startServer(false, 200, null, new AtomicReference<>(), new byte[0]);
        NetEaseMusicClient musicClient = mock(NetEaseMusicClient.class);
        when(musicClient.fetchLyric(100L)).thenReturn(CHORUS_LRC);
        when(musicClient.downloadAudio(100L)).thenReturn(null);
        SingCoverService service = service(musicClient);

        SingCoverService.CoverResult result = service.generate(
                new NetEaseMusicClient.MusicSong(100L, "测试歌", "歌手", 200_000L), null, null, null, null);

        assertFalse(result.ok());
        assertEquals("no_audio", result.errorCode());
    }

    @Test
    void gpuBusyResponseMapsToGpuBusy() throws IOException {
        startServer(false, 503, "gpu_busy", new AtomicReference<>(), new byte[0]);
        NetEaseMusicClient musicClient = mock(NetEaseMusicClient.class);
        when(musicClient.fetchLyric(100L)).thenReturn(null);
        when(musicClient.downloadAudio(100L)).thenReturn("SOURCE".getBytes(StandardCharsets.UTF_8));
        SingCoverService service = service(musicClient);

        SingCoverService.CoverResult result = service.generate(
                new NetEaseMusicClient.MusicSong(100L, "测试歌", "歌手", 0L), null, 0, null, null);

        assertFalse(result.ok());
        assertEquals("gpu_busy", result.errorCode());
    }

    private SingCoverService service(NetEaseMusicClient musicClient) {
        BotSingSettings settings = new BotSingSettings(new BotSingProperties(
                true, "http://127.0.0.1:" + server.getAddress().getPort(), "tok", "ying",
                3, 55, 30, 30_000, "data/bot-songs"));
        return new SingCoverService(musicClient, new SingServiceClient(settings), settings);
    }

    private void startServer(boolean busy, int singStatus, String errorCode,
                             AtomicReference<String> capturedBody, byte[] cover) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/health", exchange -> respondJson(exchange, 200,
                "{\"status\":\"ok\",\"busy\":" + busy + ",\"free_vram_mb\":6400,\"gpu\":\"RTX 2080 SUPER\","
                        + "\"voices\":[\"ying\"]}"));
        server.createContext("/sing", exchange -> {
            capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1));
            if (singStatus == 200) {
                exchange.getResponseHeaders().add("Content-Type", "audio/mpeg");
                exchange.getResponseHeaders().add("X-Elapsed-Ms", "1234");
                exchange.sendResponseHeaders(200, cover.length);
                exchange.getResponseBody().write(cover);
                exchange.close();
            } else {
                respondJson(exchange, singStatus,
                        "{\"error\":\"" + errorCode + "\",\"message\":\"mock failure\"}");
            }
        });
        server.start();
    }

    private static void respondJson(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
