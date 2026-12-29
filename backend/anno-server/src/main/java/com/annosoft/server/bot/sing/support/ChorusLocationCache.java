package com.annosoft.server.bot.sing.support;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.annosoft.server.bot.sing.config.BotSingSettings;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * 副歌定位结果本地缓存（sing_chorus_cache，持久化到 {store-dir}/chorus-cache.json）：
 * <ul>
 *   <li>Key：线上曲库为 {@code {platform}:{songId}}（如 {@code netease:186016}），
 *       本地音频为 {@code local:{sha256(前1MB字节 + 文件总字节数)}}；</li>
 *   <li>Value：{@code startSec}、{@code source}（manual / platform / lrc / chroma / fallback）、{@code updatedAt}；</li>
 *   <li>优先级：人工纠偏（{@code manual}）永不被自动定位覆盖，命中后直接返回不经吸附。</li>
 * </ul>
 */
@Slf4j
@Component
public class ChorusLocationCache {

    public static final String SOURCE_MANUAL = "manual";
    public static final String SOURCE_PLATFORM = "platform";
    public static final String SOURCE_LRC = "lrc";
    public static final String SOURCE_CHROMA = "chroma";
    public static final String SOURCE_FALLBACK = "fallback";

    private static final String CACHE_FILE_NAME = "chorus-cache.json";
    private static final int LOCAL_HASH_PREFIX_BYTES = 1024 * 1024; // 1MB

    public record Entry(double startSec, String source, long updatedAt) {

        public boolean isManual() {
            return SOURCE_MANUAL.equalsIgnoreCase(source);
        }
    }

    private final Supplier<Path> fileSupplier;
    private final Object lock = new Object();
    private Path loadedPath;
    private Map<String, Entry> entries = new LinkedHashMap<>();

    @Autowired
    public ChorusLocationCache(BotSingSettings settings) {
        this(() -> {
            String storeDir = settings.current().storeDir();
            String dir = storeDir == null || storeDir.isBlank() ? "data/bot-songs" : storeDir.strip();
            return Path.of(dir, CACHE_FILE_NAME);
        });
    }

    public ChorusLocationCache(Path cacheFile) {
        this(() -> cacheFile);
    }

    ChorusLocationCache(Supplier<Path> fileSupplier) {
        this.fileSupplier = fileSupplier;
    }

    public static String onlineKey(String platform, long songId) {
        String p = (platform == null || platform.isBlank()) ? "netease" : platform.strip().toLowerCase();
        return p + ":" + songId;
    }

    /**
     * 本地上传音频缓存键：local:{sha256(前1MB字节 + 8字节总长度)}
     */
    public static String localKey(byte[] audioBytes) {
        if (audioBytes == null || audioBytes.length == 0) {
            return "local:empty";
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            int prefixLen = Math.min(audioBytes.length, LOCAL_HASH_PREFIX_BYTES);
            md.update(audioBytes, 0, prefixLen);
            md.update(ByteBuffer.allocate(Long.BYTES).putLong(audioBytes.length).array());
            return "local:" + HexFormat.of().formatHex(md.digest());
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public Optional<Entry> get(String key) {
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }
        synchronized (lock) {
            ensureLoaded();
            return Optional.ofNullable(entries.get(key));
        }
    }

    /**
     * 写入自动定位结果（已存在人工纠偏 manual 时跳过，避免覆盖人工设定）
     */
    public void putAuto(String key, double startSec, String source) {
        if (key == null || key.isBlank()) {
            return;
        }
        synchronized (lock) {
            ensureLoaded();
            Entry existing = entries.get(key);
            if (existing != null && existing.isManual()) {
                return;
            }
            entries.put(key, new Entry(round2(Math.max(0.0, startSec)), source, System.currentTimeMillis()));
            persist();
        }
    }

    /**
     * 写入人工纠偏起点（覆盖旧值，后续命中直接返回且不经过吸附）
     */
    public void putManual(String key, double startSec) {
        if (key == null || key.isBlank()) {
            return;
        }
        synchronized (lock) {
            ensureLoaded();
            entries.put(key, new Entry(round2(Math.max(0.0, startSec)), SOURCE_MANUAL, System.currentTimeMillis()));
            persist();
        }
    }

    public void remove(String key) {
        if (key == null || key.isBlank()) {
            return;
        }
        synchronized (lock) {
            ensureLoaded();
            if (entries.remove(key) != null) {
                persist();
            }
        }
    }

    private void ensureLoaded() {
        Path path = fileSupplier.get().toAbsolutePath().normalize();
        if (path.equals(loadedPath)) {
            return;
        }
        Map<String, Entry> map = new LinkedHashMap<>();
        if (Files.isRegularFile(path)) {
            try {
                String content = Files.readString(path, StandardCharsets.UTF_8);
                if (!content.isBlank()) {
                    JSONObject root = JSONUtil.parseObj(content);
                    for (String k : root.keySet()) {
                        JSONObject item = root.getJSONObject(k);
                        if (item == null) {
                            continue;
                        }
                        Double startSec = item.getDouble("startSec");
                        String source = item.getStr("source", SOURCE_FALLBACK);
                        long updatedAt = item.getLong("updatedAt", 0L);
                        if (startSec != null && startSec >= 0) {
                            map.put(k, new Entry(startSec, source, updatedAt));
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("副歌定位缓存读取失败（忽略旧缓存）: path={}, err={}", path, e.getMessage());
            }
        }
        this.entries = map;
        this.loadedPath = path;
    }

    private void persist() {
        Path path = loadedPath != null ? loadedPath : fileSupplier.get().toAbsolutePath().normalize();
        try {
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }
            JSONObject root = JSONUtil.createObj();
            for (Map.Entry<String, Entry> e : entries.entrySet()) {
                Entry v = e.getValue();
                root.set(e.getKey(), JSONUtil.createObj()
                        .set("startSec", v.startSec())
                        .set("source", v.source())
                        .set("updatedAt", v.updatedAt()));
            }
            Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(tmp, root.toStringPretty(), StandardCharsets.UTF_8);
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            log.warn("副歌定位缓存写入失败（不影响点唱）: path={}, err={}", path, e.getMessage());
        }
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
