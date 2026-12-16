package com.annosoft.server.bot.music.client;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 网易云音乐搜索客户端：公开搜索接口（无需 cookie/key，带 Referer 即可），取第一条命中歌曲的 id。
 * 拿到的 id 交给 NapCat [CQ:music,type=163,id=x] 发音卡（签名服务按 id 反查封面/歌手/播放直链）。
 * 与音乐分享服务同生灭（anno.music.enabled）。接口非官方、可能失效，失败返回 null 由上层降级。
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "anno.music", name = "enabled", havingValue = "true")
public class NetEaseMusicClient {

    private static final String SEARCH_URL = "https://music.163.com/api/search/get/web";
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    /** 命中歌曲：id 发音卡用，title/artist 落库与上下文占位用 */
    public record MusicSong(long id, String title, String artist) {
    }

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    /**
     * 搜歌取第一条命中（query 通常是「歌名 歌手」）；无结果/异常返回 null（上层降级不分享）。
     * 不抛异常——搜歌失败不该打断已生成的文字回复
     */
    public MusicSong searchFirst(String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        try {
            String url = SEARCH_URL + "?s=" + URLEncoder.encode(query.trim(), StandardCharsets.UTF_8)
                    + "&type=1&limit=5&offset=0";
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(TIMEOUT)
                    .header("Referer", "https://music.163.com/")
                    .header("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36")
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                log.warn("网易云搜歌返回非 200: query={}, status={}", query, response.statusCode());
                return null;
            }
            return parseFirst(response.body());
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("网易云搜歌失败，降级不分享: query={}", query, e);
            return null;
        }
    }

    private static MusicSong parseFirst(String body) throws IOException {
        JSONObject result = JSONUtil.parseObj(body).getJSONObject("result");
        JSONArray songs = result == null ? null : result.getJSONArray("songs");
        if (songs == null || songs.isEmpty()) {
            return null;
        }
        JSONObject first = songs.getJSONObject(0);
        long id = first.getLong("id", 0L);
        if (id <= 0) {
            return null;
        }
        String title = first.getStr("name", "");
        JSONArray artists = first.getJSONArray("artists");
        String artist = artists == null || artists.isEmpty() ? "" : artists.getJSONObject(0).getStr("name", "");
        return new MusicSong(id, title, artist);
    }
}