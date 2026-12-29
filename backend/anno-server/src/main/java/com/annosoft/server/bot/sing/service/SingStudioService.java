package com.annosoft.server.bot.sing.service;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.annosoft.common.exception.BusinessException;
import com.annosoft.common.result.ErrorCode;
import com.annosoft.server.bot.music.client.NetEaseMusicClient;
import com.annosoft.server.bot.sing.client.SingServiceClient;
import com.annosoft.server.bot.sing.config.BotSingProperties;
import com.annosoft.server.bot.sing.config.BotSingSettings;
import com.annosoft.server.bot.sing.vo.SingStudioVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 点唱台（独立管理页，不依赖 onebot 开关）：搜索网易云候选歌 → 调 {@link SingCoverService} 生成翻唱
 * （与 bot 点唱共用同一台式机歌声服务与副歌选取逻辑）→ 落盘 {store-dir}/studio/{时间}-{songId}.mp3
 * + 同名 .json 侧车（歌名/音色/参数/耗时），提供历史列表与音频读取。
 * 独立页面不走群聊限额与消息下发，仅生成、试听、下载。
 */
@Slf4j
@Service
public class SingStudioService {

    private static final Pattern VOICE_ID_RE = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");
    private static final Pattern FILE_NAME_RE = Pattern.compile("^[A-Za-z0-9._-]+$");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    private static final int SEARCH_LIMIT = 8;
    private static final int HISTORY_LIMIT = 50;
    private static final int MAX_QUERY_LENGTH = 80;
    private static final int MAX_TITLE_LENGTH = 120;
    private static final int MAX_ARTIST_LENGTH = 80;

    private final BotSingSettings settings;
    private final ObjectProvider<SingCoverService> coverProvider;
    private final ObjectProvider<SingServiceClient> clientProvider;
    private final NetEaseMusicClient musicClient;

    public SingStudioService(BotSingSettings settings, ObjectProvider<SingCoverService> coverProvider,
                             ObjectProvider<SingServiceClient> clientProvider, NetEaseMusicClient musicClient) {
        this.settings = settings;
        this.coverProvider = coverProvider;
        this.clientProvider = clientProvider;
        this.musicClient = musicClient;
    }

    public SingStudioVO.Options options() {
        BotSingProperties props = settings.current();
        boolean enabled = props.enabled();
        SingCoverService cover = coverProvider.getIfAvailable();
        boolean configured = cover != null && cover.isReady();
        SingServiceClient client = clientProvider.getIfAvailable();
        SingServiceClient.Health health = configured && client != null ? client.health() : null;
        String defaultVoice = cover != null ? cover.effectiveVoiceId(null) : props.voiceId();
        List<String> voices = new ArrayList<>();
        if (health != null && health.voices() != null && !health.voices().isEmpty()) {
            voices.addAll(health.voices());
        } else if (defaultVoice != null && !defaultVoice.isBlank()) {
            voices.add(defaultVoice);
        }
        return new SingStudioVO.Options(
                enabled,
                configured,
                health != null,
                health != null && health.busy(),
                health == null ? null : health.freeVramMb(),
                health == null ? null : health.gpu(),
                voices,
                defaultVoice,
                cover != null ? cover.defaultClipSeconds() : props.clipDurationSeconds(),
                cover != null ? cover.defaultDiffusionSteps() : props.diffusionSteps(),
                props.dailyLimitPerGroup());
    }

    public SingStudioVO.SearchResult search(String query) {
        if (query == null || query.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请输入歌名或歌手");
        }
        String trimmed = query.trim();
        if (trimmed.length() > MAX_QUERY_LENGTH) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "搜索关键词请控制在 " + MAX_QUERY_LENGTH + " 字以内");
        }
        List<SingStudioVO.SongItem> songs = musicClient.searchTop(trimmed, SEARCH_LIMIT).stream()
                .map(song -> new SingStudioVO.SongItem(song.id(), song.title(), song.artist(), song.durationMs()))
                .toList();
        return new SingStudioVO.SearchResult(trimmed, songs);
    }

    public SingStudioVO.CoverItem generate(SingStudioVO.GenerateRequest req) {
        if (req == null || req.songId() == null || req.songId() <= 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请先搜索并选择要唱的歌");
        }
        BotSingProperties props = settings.current();
        SingCoverService cover = coverProvider.getIfAvailable();
        if (!props.enabled() || cover == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "点唱模块未开启（anno.sing.enabled=false）");
        }
        if (!cover.isReady()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "点唱服务未配置（anno.sing.base-url 留空）");
        }
        String voiceId = req.voiceId() == null ? null : req.voiceId().trim();
        if (voiceId != null && !voiceId.isEmpty() && !VOICE_ID_RE.matcher(voiceId).matches()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "音色名仅支持字母、数字、下划线和中划线");
        }
        if (req.startSec() != null && req.startSec() < 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "起点秒数不能为负");
        }
        if (req.durationSec() != null && (req.durationSec() < 5 || req.durationSec() > 60)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "截取时长需在 5~60 秒之间");
        }
        if (req.diffusionSteps() != null && (req.diffusionSteps() < 10 || req.diffusionSteps() > 50)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "扩散步数需在 10~50 之间");
        }
        String title = trimTo(req.title(), MAX_TITLE_LENGTH);
        String artist = trimTo(req.artist(), MAX_ARTIST_LENGTH);
        long durationMs = req.durationMs() == null ? 0L : Math.max(0L, req.durationMs());
        NetEaseMusicClient.MusicSong song = new NetEaseMusicClient.MusicSong(req.songId(), title, artist, durationMs);

        SingCoverService.CoverResult result = cover.generate(
                song, voiceId, req.startSec(), req.durationSec(), req.diffusionSteps());
        if (!result.ok()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, friendlyError(result));
        }
        return saveItem(song, result);
    }

    public SingStudioVO.History history() {
        Path dir = studioDir();
        if (!Files.isDirectory(dir)) {
            return new SingStudioVO.History(List.of());
        }
        List<SingStudioVO.CoverItem> items = new ArrayList<>();
        try (Stream<Path> stream = Files.list(dir)) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase().endsWith(".mp3"))
                    .forEach(path -> {
                        SingStudioVO.CoverItem item = readItem(dir, path);
                        if (item != null) {
                            items.add(item);
                        }
                    });
        } catch (Exception e) {
            log.warn("点唱台读取历史失败: {}", e.getMessage());
            return new SingStudioVO.History(List.of());
        }
        items.sort(Comparator.comparingLong(SingStudioVO.CoverItem::createdAt).reversed());
        List<SingStudioVO.CoverItem> limited = items.size() > HISTORY_LIMIT
                ? new ArrayList<>(items.subList(0, HISTORY_LIMIT)) : items;
        return new SingStudioVO.History(limited);
    }

    public SingStudioVO.LoadedAudio loadAudio(String fileName) {
        if (fileName == null || !FILE_NAME_RE.matcher(fileName).matches() || fileName.contains("..")) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "非法文件名");
        }
        Path dir = studioDir().toAbsolutePath().normalize();
        Path file = dir.resolve(fileName).normalize();
        if (!file.startsWith(dir) || !Files.isRegularFile(file)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "翻唱音频不存在");
        }
        try {
            return new SingStudioVO.LoadedAudio(Files.readAllBytes(file), "audio/mpeg");
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "读取翻唱音频失败");
        }
    }

    private SingStudioVO.CoverItem saveItem(NetEaseMusicClient.MusicSong song, SingCoverService.CoverResult result) {
        Path dir = studioDir();
        long now = System.currentTimeMillis();
        String baseName = TS.format(LocalDateTime.now()) + "-" + song.id();
        String fileName = baseName + ".mp3";
        try {
            Files.createDirectories(dir);
            Files.write(dir.resolve(fileName), result.audio());
            String meta = JSONUtil.createObj()
                    .set("title", song.title())
                    .set("artist", song.artist())
                    .set("songId", song.id())
                    .set("voiceId", result.voiceId())
                    .set("startSec", result.startSec())
                    .set("durationSec", result.durationSec())
                    .set("diffusionSteps", result.diffusionSteps())
                    .set("elapsedMs", result.elapsedMs())
                    .set("serverElapsedMs", result.serverElapsedMs())
                    .set("sizeBytes", result.audio().length)
                    .set("createdAt", now)
                    .toString();
            Files.writeString(dir.resolve(baseName + ".json"), meta);
        } catch (Exception e) {
            log.warn("点唱台保存翻唱失败: {}", e.getMessage());
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "保存翻唱音频失败");
        }
        return new SingStudioVO.CoverItem(fileName, audioUrl(fileName), song.title(), song.artist(), song.id(),
                result.voiceId(), result.startSec(), result.durationSec(), result.diffusionSteps(),
                result.audio().length, result.elapsedMs(), now);
    }

    private SingStudioVO.CoverItem readItem(Path dir, Path audioFile) {
        String fileName = audioFile.getFileName().toString();
        String baseName = fileName.substring(0, fileName.length() - 4);
        Path sidecar = dir.resolve(baseName + ".json");
        if (!Files.isRegularFile(sidecar)) {
            return null;
        }
        try {
            JSONObject json = JSONUtil.parseObj(Files.readString(sidecar));
            return new SingStudioVO.CoverItem(
                    fileName,
                    audioUrl(fileName),
                    json.getStr("title", ""),
                    json.getStr("artist", ""),
                    json.getLong("songId", 0L),
                    json.getStr("voiceId", ""),
                    json.getDouble("startSec", 0.0),
                    json.getInt("durationSec", 0),
                    json.getInt("diffusionSteps", 0),
                    json.getLong("sizeBytes", Files.size(audioFile)),
                    json.getLong("elapsedMs", 0L),
                    json.getLong("createdAt", Files.getLastModifiedTime(audioFile).toMillis()));
        } catch (Exception e) {
            return null;
        }
    }

    private Path studioDir() {
        String storeDir = settings.current().storeDir();
        String dir = storeDir == null || storeDir.isBlank() ? "data/bot-songs" : storeDir.strip();
        return Path.of(dir, "studio");
    }

    private static String audioUrl(String fileName) {
        return "/api/bot/sing/audio/" + fileName;
    }

    private static String friendlyError(SingCoverService.CoverResult result) {
        String code = result.errorCode() == null ? "" : result.errorCode();
        return switch (code) {
            case "not_configured" -> "点唱服务未配置（anno.sing.base-url 留空）";
            case "unreachable" -> "台式机歌声服务不可达（未开机 / 服务未起 / 防火墙）";
            case "busy", "http_429" -> "台式机正在唱另一首，请稍后再试";
            case "gpu_busy", "http_503" -> "台式机显存正被占用（可能正在打游戏），请稍后再试";
            case "no_audio" -> "网易云原曲不可用（VIP/无版权或接口异常）";
            default -> "歌声生成失败" + (result.errorMessage() == null || result.errorMessage().isBlank()
                    ? "：" + code : "：" + result.errorMessage());
        };
    }

    private static String trimTo(String text, int max) {
        if (text == null) {
            return "";
        }
        String trimmed = text.strip();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }
}
