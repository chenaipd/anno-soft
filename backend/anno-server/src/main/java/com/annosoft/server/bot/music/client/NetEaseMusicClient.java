package com.annosoft.server.bot.music.client;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 网易云音乐公开接口客户端（无需 cookie/key，带 Referer 即可）：
 * <ul>
 *   <li>搜歌取第一条命中（音乐卡片分享与点唱共用）；</li>
 *   <li>歌词接口取 LRC（点唱用：按重复段落选副歌起点）；</li>
 *   <li>原曲外链下载 mp3（点唱用：VIP/无版权曲外链会 302 到 404 或返回非音频，
 *       校验响应后返回 null 由上层降级）。接口非官方、可能失效，失败均返回 null。</li>
 * </ul>
 * 音乐分享与点唱共用本客户端，因此不挂 anno.music 开关（各自 Service 各自 conditional）。
 */
@Slf4j
@Component
public class NetEaseMusicClient {

    private static final String SEARCH_URL = "https://music.163.com/api/search/get/web";
    private static final String LYRIC_URL = "https://music.163.com/api/song/lyric?id=%d&lv=1&kv=1&tv=-1";
    /**
     * 原曲外链：可用时 302 到 CDN mp3，不可用（VIP/无版权）时 302 到 music.163.com/404
     */
    private static final String OUTER_AUDIO_URL = "https://music.163.com/song/media/outer/url?id=%d.mp3";
    private static final String REFERER = "https://music.163.com/";
    private static final String USER_AGENT = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36";
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final Duration DOWNLOAD_TIMEOUT = Duration.ofSeconds(60);
    /**
     * 原曲音频大小下限（低于视为 404/错误页等非音频响应）与上限（台式机上传限制 30MB）
     */
    private static final int MIN_AUDIO_BYTES = 50_000;
    private static final int MAX_AUDIO_BYTES = 30 * 1024 * 1024;

    /**
     * 命中歌曲：id 发音卡/点唱用，title/artist 落库与上下文占位用，durationMs 点唱选段裁剪用（未知为 0）
     */
    public record MusicSong(long id, String title, String artist, long durationMs) {
    }

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    /**
     * 外链 302 的 Location 是 http:// CDN（https→http 降级跳转），NORMAL 不会跟，下载原曲需 ALWAYS
     */
    private final HttpClient audioHttp = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.ALWAYS)
            .build();

    /**
     * 搜歌取第一条命中（query 通常是「歌名 歌手」）；无结果/异常返回 null（上层降级不分享/不点唱）。
     * 不抛异常——搜歌失败不该打断已生成的文字回复
     */
    public MusicSong searchFirst(String query) {
        List<MusicSong> songs = searchTop(query, 5);
        return songs.isEmpty() ? null : songs.get(0);
    }

    /**
     * 搜歌取前 limit 条命中（点唱台搜索候选列表用，limit 上限 20）；无结果/异常返回空列表。
     * 不抛异常——搜索失败只让候选列表为空
     */
    public List<MusicSong> searchTop(String query, int limit) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        int safeLimit = Math.max(1, Math.min(limit, 20));
        try {
            String url = SEARCH_URL + "?s=" + URLEncoder.encode(query.trim(), StandardCharsets.UTF_8)
                    + "&type=1&limit=" + safeLimit + "&offset=0";
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(TIMEOUT)
                    .header("Referer", REFERER)
                    .header("User-Agent", USER_AGENT)
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                log.warn("网易云搜歌返回非 200: query={}, status={}", query, response.statusCode());
                return List.of();
            }
            return parseSongs(response.body());
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("网易云搜歌失败，降级不分享: query={}", query, e);
            return List.of();
        }
    }

    /**
     * 取歌词 LRC 原文（点唱选副歌起点用）；无歌词/接口异常返回 null
     */
    public String fetchLyric(long songId) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(String.format(LYRIC_URL, songId)))
                    .timeout(TIMEOUT)
                    .header("Referer", REFERER)
                    .header("User-Agent", USER_AGENT)
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                log.warn("网易云歌词接口返回非 200: songId={}, status={}", songId, response.statusCode());
                return null;
            }
            JSONObject lrc = JSONUtil.parseObj(response.body()).getJSONObject("lrc");
            String lyric = lrc == null ? null : lrc.getStr("lyric");
            return lyric == null || lyric.isBlank() ? null : lyric;
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("网易云歌词获取失败: songId={}", songId, e);
            return null;
        }
    }

    /**
     * 下载原曲 mp3 字节（点唱上传台式机用）；VIP/无版权曲外链落到 404 页或返回非音频，
     * 校验响应状态、大小与音频特征后返回 null（上层降级音乐卡片）
     */
    public byte[] downloadAudio(long songId) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(String.format(OUTER_AUDIO_URL, songId)))
                    .timeout(DOWNLOAD_TIMEOUT)
                    .header("Referer", REFERER)
                    .header("User-Agent", USER_AGENT)
                    .GET()
                    .build();
            HttpResponse<byte[]> response = audioHttp.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                log.warn("网易云原曲下载返回非 200: songId={}, status={}", songId, response.statusCode());
                return null;
            }
            byte[] bytes = response.body();
            String contentType = response.headers().firstValue("Content-Type").orElse("");
            if (bytes == null || bytes.length < MIN_AUDIO_BYTES || bytes.length > MAX_AUDIO_BYTES
                    || !looksLikeAudio(bytes, contentType)) {
                log.warn("网易云原曲音频不可用（VIP/无版权或返回非音频）: songId={}, bytes={}, contentType={}",
                        songId, bytes == null ? 0 : bytes.length, contentType);
                return null;
            }
            log.info("网易云原曲已下载: songId={}, bytes={}", songId, bytes.length);
            return bytes;
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("网易云原曲下载失败: songId={}", songId, e);
            return null;
        }
    }

    private static List<MusicSong> parseSongs(String body) throws IOException {
        JSONObject result = JSONUtil.parseObj(body).getJSONObject("result");
        JSONArray songs = result == null ? null : result.getJSONArray("songs");
        if (songs == null || songs.isEmpty()) {
            return List.of();
        }
        List<MusicSong> list = new ArrayList<>(songs.size());
        for (int i = 0; i < songs.size(); i++) {
            JSONObject song = songs.getJSONObject(i);
            if (song == null) {
                continue;
            }
            long id = song.getLong("id", 0L);
            if (id <= 0) {
                continue;
            }
            String title = song.getStr("name", "");
            JSONArray artists = song.getJSONArray("artists");
            String artist = artists == null || artists.isEmpty() ? "" : artists.getJSONObject(0).getStr("name", "");
            long durationMs = song.getLong("duration", 0L);
            list.add(new MusicSong(id, title, artist, durationMs));
        }
        return list;
    }

    /**
     * 音频特征校验：ID3/FLAC/OGG/RIFF 魔数或 MP3 帧同步，或响应头声明 audio；拦截 404 HTML 页
     */
    private static boolean looksLikeAudio(byte[] bytes, String contentType) {
        if (bytes.length >= 4) {
            if (bytes[0] == 'I' && bytes[1] == 'D' && bytes[2] == '3') {
                return true;
            }
            if (bytes[0] == 'f' && bytes[1] == 'L' && bytes[2] == 'a' && bytes[3] == 'C') {
                return true;
            }
            if (bytes[0] == 'O' && bytes[1] == 'g' && bytes[2] == 'g' && bytes[3] == 'S') {
                return true;
            }
            if (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F') {
                return true;
            }
        }
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xE0) == 0xE0) {
            return true;
        }
        String lower = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        return lower.startsWith("audio") || lower.contains("octet-stream");
    }
}
