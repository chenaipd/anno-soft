package com.annosoft.server.bot.sing.client;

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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SingServiceClientTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void healthParsesBusyAndFreeVram() throws IOException {
        startServer(exchange -> respondJson(exchange, 200,
                "{\"status\":\"ok\",\"busy\":false,\"free_vram_mb\":6400,\"gpu\":\"NVIDIA GeForce RTX 2080 SUPER\","
                        + "\"voices\":[\"ying\",\"demo\"]}"));
        SingServiceClient client = client(baseUrl(), "tok");

        SingServiceClient.Health health = client.health();

        assertNotNull(health);
        assertFalse(health.busy());
        assertEquals(6400, health.freeVramMb());
        assertEquals("NVIDIA GeForce RTX 2080 SUPER", health.gpu());
        assertEquals(java.util.List.of("ying", "demo"), health.voices());
    }

    @Test
    void healthReturnsNullWhenUnreachable() {
        SingServiceClient client = client("http://127.0.0.1:1", "tok");
        assertNull(client.health());
    }

    @Test
    void singSendsMultipartWithTokenAndReturnsAudio() throws IOException {
        byte[] fakeAudio = "FAKE-COVER-MP3-BYTES".getBytes(StandardCharsets.UTF_8);
        AtomicReference<String> capturedBody = new AtomicReference<>();
        AtomicReference<String> capturedToken = new AtomicReference<>();
        AtomicReference<String> capturedContentType = new AtomicReference<>();
        startServer(exchange -> {
            capturedToken.set(exchange.getRequestHeaders().getFirst("X-Sing-Token"));
            capturedContentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1));
            exchange.getResponseHeaders().add("Content-Type", "audio/mpeg");
            exchange.getResponseHeaders().add("X-Elapsed-Ms", "1234");
            exchange.sendResponseHeaders(200, fakeAudio.length);
            exchange.getResponseBody().write(fakeAudio);
            exchange.close();
        });
        SingServiceClient client = client(baseUrl(), "secret-token");

        SingServiceClient.SingResponse resp = client.sing(new SingServiceClient.SingRequest(
                "SOURCE-AUDIO-BYTES".getBytes(StandardCharsets.UTF_8), "input.mp3", "hotaru_sing", 56.35, 30, 45));

        assertTrue(resp.ok());
        assertArrayEquals(fakeAudio, resp.audio());
        assertEquals(1234, resp.elapsedMs());
        assertEquals("secret-token", capturedToken.get());
        assertTrue(capturedContentType.get().startsWith("multipart/form-data"));
        String body = capturedBody.get();
        assertTrue(body.contains("name=\"audio\"; filename=\"input.mp3\""));
        assertTrue(body.contains("SOURCE-AUDIO-BYTES"));
        assertTrue(body.contains("name=\"voice_id\"") && body.contains("hotaru_sing"));
        assertTrue(body.contains("name=\"start_sec\"") && body.contains("56.35"));
        assertTrue(body.contains("name=\"duration_sec\"") && body.contains("30"));
        assertTrue(body.contains("name=\"diffusion_steps\"") && body.contains("45"));
    }

    @Test
    void singParsesBusyAndGpuBusyErrors() throws IOException {
        startServer(exchange -> respondJson(exchange, 429,
                "{\"error\":\"busy\",\"message\":\"Another singing job is in progress\"}"));
        SingServiceClient busyClient = client(baseUrl(), "tok");
        SingServiceClient.SingResponse busy = busyClient.sing(request());

        assertFalse(busy.ok());
        assertEquals(429, busy.status());
        assertEquals("busy", busy.errorCode());

        server.stop(0);
        startServer(exchange -> respondJson(exchange, 503,
                "{\"error\":\"gpu_busy\",\"message\":\"Free VRAM 100MB < threshold 5000MB\",\"free_vram_mb\":100}"));
        SingServiceClient gpuBusyClient = client(baseUrl(), "tok");
        SingServiceClient.SingResponse gpuBusy = gpuBusyClient.sing(request());

        assertFalse(gpuBusy.ok());
        assertEquals(503, gpuBusy.status());
        assertEquals("gpu_busy", gpuBusy.errorCode());
    }

    @Test
    void notConfiguredIsNotReady() {
        SingServiceClient client = client("", "tok");
        assertFalse(client.isConfigured());
        assertNull(client.health());
        SingServiceClient.SingResponse resp = client.sing(request());
        assertEquals("not_configured", resp.errorCode());
        assertFalse(resp.ok());
    }

    private SingServiceClient.SingRequest request() {
        return new SingServiceClient.SingRequest(
                "AUDIO".getBytes(StandardCharsets.UTF_8), "input.mp3", "ying", 0, 55, 30);
    }

    private SingServiceClient client(String baseUrl, String token) {
        BotSingSettings settings = new BotSingSettings(new BotSingProperties(
                true, baseUrl, token, "ying", 3, 55, 30, 30_000, "data/bot-songs"));
        return new SingServiceClient(settings);
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private void startServer(ExchangeHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> handler.handle(exchange));
        server.start();
    }

    private static void respondJson(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @FunctionalInterface
    private interface ExchangeHandler {
        void handle(HttpExchange exchange) throws IOException;
    }
}
