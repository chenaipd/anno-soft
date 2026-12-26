package com.annosoft.server.bot.sticker.service;

import cn.hutool.http.Header;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import com.annosoft.onebot.client.OneBotClient;
import com.annosoft.server.bot.groupchat.config.GroupChatSettings;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * 表情图片本地持久存储（磁盘目录 anno.onebot.group.sticker-store-dir，默认 data/bot-stickers）：
 * 收集时异步落盘、发送/展示前确保有本地字节；rkey 直链只作下载来源，不再作为展示/发送依赖。
 * <ul>
 *   <li>读取：本地文件存在且魔数校验为图片才返回；损坏/非图片缓存自动清理后重新拉取；</li>
 *   <li>补拉：本地缺失时先按记录直链下载，失败再经 OneBot get_image 用 fileKey 换新鲜直链重试一次，
 *       成功原子落盘（tmp + move），失败返回 null（调用方降级或返回 404）；</li>
 *   <li>校验：只缓存 GIF / PNG / JPEG / WebP / BMP，拒绝 CDN 错误页等非图片 200 响应；</li>
 *   <li>并发：落盘用临时文件 + 原子 move，并发重复下载不会产生半截文件。</li>
 * </ul>
 */
@Slf4j
@Component
public class BotStickerImageStore {

    private static final long MAX_STICKER_BYTES = 10 * 1024 * 1024L;
    private static final int DOWNLOAD_TIMEOUT_MS = 10_000;

    private final GroupChatSettings settings;
    private final ObjectProvider<OneBotClient> oneBotClientProvider;

    public BotStickerImageStore(GroupChatSettings settings,
                                ObjectProvider<OneBotClient> oneBotClientProvider) {
        this.settings = settings;
        this.oneBotClientProvider = oneBotClientProvider;
    }

    /**
     * 缓存目录每次解析（配置中心热改 sticker-store-dir 即时跟随）
     */
    public Path storeDir() {
        return Path.of(settings.current().stickerStoreDir());
    }

    /** file_key 是 QQ 的 hash 文件名；防路径穿越，非常规名视为非法 */
    public static boolean isSafeFileName(String fileKey) {
        return fileKey != null && !fileKey.isBlank() && fileKey.length() <= 128
                && !fileKey.contains("/") && !fileKey.contains("\\") && !fileKey.contains("..");
    }

    /** 本地缓存文件（存在且为普通文件才返回，否则 null） */
    public Path localFile(String fileKey) {
        if (!isSafeFileName(fileKey)) {
            return null;
        }
        Path path = storeDir().resolve(fileKey);
        return Files.isRegularFile(path) ? path : null;
    }

    public boolean hasLocal(String fileKey) {
        return localFile(fileKey) != null;
    }

    /**
     * 读本地缓存字节；文件缺失/读取失败/魔数非图片（旧坏缓存自动删除）返回 null
     */
    public byte[] readLocal(String fileKey) {
        Path local = localFile(fileKey);
        if (local == null) {
            return null;
        }
        try {
            byte[] bytes = Files.readAllBytes(local);
            if (bytes.length == 0 || !looksLikeImage(bytes)) {
                log.warn("表情本地缓存不是有效图片，删除后重新拉取: fileKey={}", fileKey);
                try {
                    Files.deleteIfExists(local);
                } catch (IOException ignored) {
                    // 删不掉也不影响后续覆盖写入
                }
                return null;
            }
            return bytes;
        } catch (IOException e) {
            log.warn("表情本地缓存读取失败: fileKey={}", fileKey, e);
            return null;
        }
    }

    /**
     * 确保本地有字节并返回：已缓存直接读；缺失则按记录直链下载，失败再经 OneBot get_image
     * 换新鲜直链重试，成功原子落盘；仍失败返回 null。发送与展示接口共用本入口。
     */
    public byte[] ensureLocal(String fileKey, String url) {
        if (!isSafeFileName(fileKey)) {
            return null;
        }
        byte[] cached = readLocal(fileKey);
        if (cached != null) {
            return cached;
        }
        byte[] bytes = url == null || url.isBlank() ? null : fetch(fileKey, url);
        if (bytes == null) {
            OneBotClient client = oneBotClientProvider.getIfAvailable();
            if (client != null) {
                String fresh = client.getImageUrl(fileKey);
                if (fresh != null && !fresh.isBlank() && !fresh.equals(url)) {
                    bytes = fetch(fileKey, fresh);
                }
            }
        }
        if (bytes == null) {
            return null;
        }
        saveQuietly(fileKey, bytes);
        return bytes;
    }

    /**
     * 收集消息时的异步预热（fire-and-forget，独立虚拟线程不占消息链路）：已有缓存跳过
     */
    public void downloadAsync(String fileKey, String url) {
        if (!isSafeFileName(fileKey) || hasLocal(fileKey)) {
            return;
        }
        Thread.ofVirtual().name("sticker-dl-").start(() -> {
            try {
                ensureLocal(fileKey, url);
            } catch (Exception e) {
                log.warn("表情字节缓存失败(发送时退回直链): fileKey={}", fileKey, e);
            }
        });
    }

    public void deleteLocal(String fileKey) {
        if (!isSafeFileName(fileKey)) {
            return;
        }
        try {
            Files.deleteIfExists(storeDir().resolve(fileKey));
        } catch (IOException e) {
            log.warn("表情本地字节删除失败: fileKey={}", fileKey, e);
        }
    }

    private void saveQuietly(String fileKey, byte[] bytes) {
        try {
            Path dir = storeDir();
            Files.createDirectories(dir);
            Path tmp = Files.createTempFile(dir, "dl-", ".part");
            try {
                Files.write(tmp, bytes);
                Files.move(tmp, dir.resolve(fileKey), StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            log.warn("表情字节落盘失败(不影响本次发送/展示): fileKey={}", fileKey, e);
        }
    }

    /** 单次 GET（Referer 是老 qpic 时代的下载保险，对 NTQQ 端点无害）：非 200/超限/非图片/异常一律 null */
    private byte[] fetch(String fileKey, String url) {
        try (HttpResponse resp = HttpUtil.createGet(url)
                .header(Header.REFERER, "https://image.qq.com/")
                .timeout(DOWNLOAD_TIMEOUT_MS).execute()) {
            if (!resp.isOk()) {
                log.warn("表情字节下载非 200: fileKey={}, status={}", fileKey, resp.getStatus());
                return null;
            }
            String length = resp.header(Header.CONTENT_LENGTH);
            if (length != null && Long.parseLong(length) > MAX_STICKER_BYTES) {
                return null;
            }
            byte[] bytes = resp.bodyBytes();
            if (bytes.length == 0 || bytes.length > MAX_STICKER_BYTES) {
                return null;
            }
            if (!looksLikeImage(bytes)) {
                log.warn("表情下载内容不是有效图片: fileKey={}, contentType={}, bytes={}",
                        fileKey, resp.header(Header.CONTENT_TYPE), bytes.length);
                return null;
            }
            return bytes;
        } catch (Exception e) {
            log.warn("表情字节下载失败(发送时退回直链): fileKey={}", fileKey, e);
            return null;
        }
    }

    public static boolean looksLikeImage(byte[] bytes) {
        return !"application/octet-stream".equals(sniffMime(bytes));
    }

    /**
     * 按魔数识别图片类型（本地缓存文件无扩展名，不能靠文件名判断）
     */
    public static String sniffMime(byte[] bytes) {
        if (bytes == null || bytes.length < 12) {
            return "application/octet-stream";
        }
        if (bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F') {
            return "image/gif";
        }
        if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') {
            return "image/png";
        }
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return "image/webp";
        }
        if (bytes[0] == 'B' && bytes[1] == 'M') {
            return "image/bmp";
        }
        return "application/octet-stream";
    }
}
