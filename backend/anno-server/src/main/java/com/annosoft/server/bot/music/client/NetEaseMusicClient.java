package com.annosoft.server.bot.music.client;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.annosoft.server.bot.music.config.BotMusicSettings;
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
import java.util.OptionalDouble;

/**
 * 网易云音乐客户端（带 Referer 即可匿名访问；配置登录 Cookie 后可解锁 VIP 歌曲播放地址）：
 * <ul>
 *   <li>搜歌取第一条命中（音乐卡片分享与点唱共用）；</li>
 *   <li>歌词接口取 LRC（点唱用，能量选段失败时按重复段落兜底）；</li>
 *   <li>原曲下载（点唱用）：优先调播放地址接口（匿名给免费歌 320k 直链；配了 MUSIC_U Cookie 后
 *       VIP 歌曲也可取到），失败回退公开外链；校验响应大小与音频魔数，失败返回 null 由上层降级。
 *       接口非官方、可能失效/需要登录态，失败均返回 null。</li>
 * </ul>
 * 音乐分享与点唱共用本客户端，因此不挂 anno.music 开关（各自 Service 各自 conditional）。
 */
@Slf4j
@Component
public class NetEaseMusicClient {

    private static final String SEARCH_URL = "https://music.163.com/api/search/get/web";
    private static final String LYRIC_URL = "https://music.163.com/api/song/lyric?id=%d&lv=1&kv=1&tv=-1";
    /**
     * 网易云原生高潮/副歌时间接口（返回 startTime/endTime 毫秒；设置 1.5s 短超时，失败静默降级 LRC）
     */
    private static final String CHORUS_URL = "https://music.163.com/api/song/chorus?ids=%%5B%d%%5D";
    /**
     * 播放地址接口：匿名返回免费歌直链（VIP 歌 url 为空）；带登录 Cookie 后可返回 VIP 歌直链
     */
    private static final String PLAYER_URL = "https://music.163.com/api/song/enhance/player/url?ids=%%5B%d%%5D&br=320000";
    /**
     * 公开外链兜底：可用时 302 到 CDN mp3，不可用（VIP/无版权）时 302 到 music.163.com/404
     */
    private static final String OUTER_AUDIO_URL = "https://music.163.com/song/media/outer/url?id=%d.mp3";
    private static final String REFERER = "https://music.163.com/";
    private static final String USER_AGENT = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36";
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final Duration CHORUS_TIMEOUT = Duration.ofMillis(1500);
    private static final Duration DOWNLOAD_TIMEOUT = Duration.ofSeconds(60);
    /**
     * 原曲音频大小下限（低于视为 404/错误页等非音频响应）与上限（台式机上传限制 30MB）
     */
    private static final int MIN_AUDIO_BYTES = 50_000;
    private static final int MAX_AUDIO_BYTES = 30 * 1024 * 1024;

    /**
     * CDN 节点兜底：播放入口返回的 m704/m804 等节点在部分网络下会 403（auth failed - origin failed），
     * 同一签名路径换 m701/m801 节点可正常下载
     */
    private static final List<String> FALLBACK_CDN_HOSTS = List.of("m701.music.126.net", "m801.music.126.net");

    /**
     * 命中歌曲：id 发音卡/点唱用，title/artist 落库与上下文占位用，durationMs 点唱选段裁剪用（未知为 0）
     */
    public record MusicSong(long id, String title, String artist, long durationMs) {
    }

    private final BotMusicSettings settings;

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

    public NetEaseMusicClient(BotMusicSettings settings) {
        this.settings = settings;
    }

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
     * 取歌词 LRC 原文（点唱选副歌起点与句首吸附用）；无歌词/接口异常返回 null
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
     * 取网易云原生高潮/副歌起点（秒）；1.5s 短超时，无数据/超时/异常均静默返回 empty 由上层降级
     */
    public OptionalDouble fetchChorusStartSeconds(long songId) {
        if (songId <= 0) {
            return OptionalDouble.empty();
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(String.format(CHORUS_URL, songId)))
                    .timeout(CHORUS_TIMEOUT)
                    .header("Referer", REFERER)
                    .header("User-Agent", USER_AGENT)
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                log.debug("网易云高潮接口返回非 200: songId={}, status={}", songId, response.statusCode());
                return OptionalDouble.empty();
            }
            JSONObject root = JSONUtil.parseObj(response.body());
            JSONArray list = root.getJSONArray("chorus");
            if (list == null || list.isEmpty()) {
                list = root.getJSONArray("data");
            }
            if (list == null || list.isEmpty()) {
                return OptionalDouble.empty();
            }
            JSONObject first = list.getJSONObject(0);
            Long startMs = first == null ? null : first.getLong("startTime");
            if (startMs == null || startMs < 0) {
                return OptionalDouble.empty();
            }
            return OptionalDouble.of(startMs / 1000.0);
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.debug("网易云高潮接口获取失败（静默降级）: songId={}, err={}", songId, e.toString());
            return OptionalDouble.empty();
        }
    }

    /**
     * 下载原曲音频字节（点唱上传台式机用）：先走播放地址接口（配置 Cookie 时 VIP 歌曲可下载），
     * 取不到直链或下载校验失败再回退公开外链；都失败返回 null（上层降级音乐卡片）
     */
    public byte[] downloadAudio(long songId) {
        String playerUrl = resolvePlayerUrl(songId);
        if (playerUrl != null) {
            byte[] bytes = fetchAudioBytes(songId, playerUrl, "播放地址");
            if (bytes != null) {
                return bytes;
            }
        }
        byte[] bytes = fetchAudioBytes(songId, String.format(OUTER_AUDIO_URL, songId), "公开外链");
        if (bytes == null) {
            log.warn("网易云原曲不可用（VIP/无版权；未配置或失效 Cookie 时 VIP 歌曲取不到播放地址）: songId={}, cookieConfigured={}",
                    songId, !cookieHeader().isEmpty());
        }
        return bytes;
    }

    /**
     * 播放地址接口取直链：匿名返回免费歌 320k 直链，VIP 歌 url 为空；配置登录 Cookie 后可返回 VIP 直链。
     * 异常/空 url 返回 null（由调用方回退外链）
     */
    private String resolvePlayerUrl(long songId) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(String.format(PLAYER_URL, songId)))
                    .timeout(TIMEOUT)
                    .header("Referer", REFERER)
                    .header("User-Agent", USER_AGENT)
                    .GET();
            String cookie = cookieHeader();
            if (!cookie.isEmpty()) {
                builder.header("Cookie", cookie);
            }
            HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                log.warn("网易云播放地址接口返回非 200: songId={}, status={}", songId, response.statusCode());
                return null;
            }
            JSONArray data = JSONUtil.parseObj(response.body()).getJSONArray("data");
            if (data == null || data.isEmpty()) {
                return null;
            }
            JSONObject first = data.getJSONObject(0);
            String url = first == null ? null : first.getStr("url");
            if (url == null || url.isBlank()) {
                Integer fee = first == null ? null : first.getInt("fee");
                log.debug("网易云播放地址为空（可能是 VIP 歌曲/无版权/Cookie 失效）: songId={}, fee={}, cookieConfigured={}",
                        songId, fee, !cookie.isEmpty());
                return null;
            }
            return url;
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("网易云播放地址获取失败: songId={}", songId, e);
            return null;
        }
    }

    /**
     * 下载指定 URL 的音频并校验（状态、大小、Content-Type、音频魔数）；失败返回 null。
     * CDN 节点 403/异常时用同一路径换兜底节点重试
     */
    private byte[] fetchAudioBytes(long songId, String audioUrl, String source) {
        byte[] bytes = fetchOnce(songId, audioUrl, source);
        if (bytes != null) {
            return bytes;
        }
        String pathQuery = extractCdnPathQuery(audioUrl);
        if (pathQuery == null) {
            return null;
        }
        String failedHost = hostOf(audioUrl);
        for (String host : FALLBACK_CDN_HOSTS) {
            if (host.equals(failedHost)) {
                continue;
            }
            byte[] alt = fetchOnce(songId, "http://" + host + pathQuery, source + "@" + host);
            if (alt != null) {
                log.info("网易云 CDN 切换节点下载成功: songId={}, source={}, host={}->{}",
                        songId, source, failedHost, host);
                return alt;
            }
        }
        return null;
    }

    private byte[] fetchOnce(long songId, String audioUrl, String source) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(audioUrl))
                    .timeout(DOWNLOAD_TIMEOUT)
                    .header("Referer", REFERER)
                    .header("User-Agent", USER_AGENT)
                    .GET()
                    .build();
            HttpResponse<byte[]> response = audioHttp.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                log.warn("网易云原曲下载返回非 200: songId={}, source={}, status={}", songId, source, response.statusCode());
                return null;
            }
            byte[] bytes = response.body();
            String contentType = response.headers().firstValue("Content-Type").orElse("");
            if (bytes == null || bytes.length < MIN_AUDIO_BYTES || bytes.length > MAX_AUDIO_BYTES
                    || !looksLikeAudio(bytes, contentType)) {
                log.warn("网易云原曲音频不可用（返回非音频）: songId={}, source={}, bytes={}, contentType={}",
                        songId, source, bytes == null ? 0 : bytes.length, contentType);
                return null;
            }
            log.info("网易云原曲已下载: songId={}, source={}, bytes={}", songId, source, bytes.length);
            return bytes;
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("网易云原曲下载失败: songId={}, source={}", songId, source, e);
            return null;
        }
    }

    /**
     * 提取 music.126.net CDN 链接的路径+查询串（用于换节点重试）；非 CDN 域名返回 null
     */
    private static String extractCdnPathQuery(String audioUrl) {
        try {
            URI uri = URI.create(audioUrl);
            String host = uri.getHost();
            if (host == null || !host.endsWith("music.126.net")) {
                return null;
            }
            String path = uri.getRawPath();
            if (path == null || path.isEmpty()) {
                return null;
            }
            String query = uri.getRawQuery();
            return query == null || query.isEmpty() ? path : path + "?" + query;
        } catch (Exception e) {
            return null;
        }
    }

    private static String hostOf(String audioUrl) {
        try {
            return URI.create(audioUrl).getHost();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 登录 Cookie 头：可填整段浏览器 Cookie（含 MUSIC_U=...）或仅 MUSIC_U 的值；
     * 未配置返回空串。不打印内容到日志
     */
    private String cookieHeader() {
        String cookie = settings == null ? null : settings.current().cookie();
        if (cookie == null || cookie.isBlank()) {
            return "";
        }
        String trimmed = cookie.strip().replaceAll("\\s*\\r?\\n\\s*", " ");
        return trimmed.contains("=") ? trimmed : "MUSIC_U=" + trimmed;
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
        if (bytes.length >= 8 && bytes[4] == 'f' && bytes[5] == 't' && bytes[6] == 'y' && bytes[7] == 'p') {
            return true; // MP4/M4A 容器
        }
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xE0) == 0xE0) {
            return true;
        }
        String lower = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        return lower.startsWith("audio") || lower.contains("octet-stream");
    }
}
