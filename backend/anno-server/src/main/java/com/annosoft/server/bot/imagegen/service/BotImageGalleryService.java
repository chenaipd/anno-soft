package com.annosoft.server.bot.imagegen.service;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.annosoft.common.exception.BusinessException;
import com.annosoft.common.result.ErrorCode;
import com.annosoft.server.bot.imagegen.config.BotImageGenProperties;
import com.annosoft.server.bot.imagegen.config.BotImageGenSettings;
import com.annosoft.server.bot.imagegen.vo.BotImageGalleryVO;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * 生图画廊（只读本地落盘字节图 + 现场试画）：列 storeDir 下的生成图并读取同名 json 侧车里的 prompt；
 * 预览生成直接调用当前 provider（local 零费用占位图 / qwen 按张计费），不经过群聊发送链路。
 */
@Service
public class BotImageGalleryService {

    private static final int MAX_PROMPT_LENGTH = 300;
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    private final ObjectProvider<BotImageGenSettings> settingsProvider;
    private final ObjectProvider<BotImageGenProvider> providersProvider;

    public BotImageGalleryService(ObjectProvider<BotImageGenSettings> settingsProvider,
                                  ObjectProvider<BotImageGenProvider> providersProvider) {
        this.settingsProvider = settingsProvider;
        this.providersProvider = providersProvider;
    }

    public BotImageGalleryVO overview() {
        BotImageGenProperties props = currentProps();
        String providerName = props != null ? props.provider() : "disabled";
        String storeDir = props != null ? props.storeDir() : "data/bot-images";
        boolean enabled = props != null && props.enabled();
        BotImageGenProvider provider = resolveProvider(providerName);
        boolean ready = enabled && provider != null;
        List<BotImageGalleryVO.Item> items = enabled ? listItems(Path.of(storeDir)) : List.of();
        return new BotImageGalleryVO(
                enabled,
                ready,
                providerName,
                storeDir,
                props != null ? props.dailyLimitPerGroup() : 0,
                items);
    }

    public BotImageGalleryVO.PreviewResult preview(String prompt) {
        BotImageGenProperties props = currentProps();
        if (props == null || !props.enabled()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "生图模块未开启（anno.imagegen.enabled=false）");
        }
        if (prompt == null || prompt.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请输入画面描述");
        }
        String text = prompt.trim();
        if (text.length() > MAX_PROMPT_LENGTH) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "画面描述请控制在 " + MAX_PROMPT_LENGTH + " 字以内");
        }
        BotImageGenProvider provider = resolveProvider(props.provider());
        if (provider == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "生图提供方未就绪（provider=" + props.provider() + "），请检查配置或对应 key");
        }
        long started = System.currentTimeMillis();
        BotImageGenProvider.ImageResult result;
        try {
            result = provider.generate(text);
        } catch (Exception e) {
            result = null;
        }
        long latency = System.currentTimeMillis() - started;
        if (result == null || (result.bytes() == null && result.url() == null)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "图片生成失败，请稍后重试或查看后端日志");
        }
        if (result.bytes() != null) {
            String fileName = savedFileName(provider, result, text, Path.of(props.storeDir()));
            String mime = "png".equalsIgnoreCase(result.fileExt()) || result.fileExt() == null
                    ? "image/png" : "image/" + result.fileExt().toLowerCase(Locale.ROOT);
            String dataUrl = "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(result.bytes());
            return new BotImageGalleryVO.PreviewResult("bytes", fileName, dataUrl,
                    fileName == null ? null : "/api/bot/images/" + fileName,
                    text, provider.name(), latency);
        }
        return new BotImageGalleryVO.PreviewResult("url", null, null, result.url(),
                text, provider.name(), latency);
    }

    /**
     * 读取指定图片字节（严格文件名白名单 + 目录归一化校验，防路径穿越）
     */
    public LoadedImage load(String fileName, String storeDir) {
        if (fileName == null || !fileName.matches("[A-Za-z0-9._-]+") || fileName.contains("..")) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "非法文件名");
        }
        Path dir = Path.of(storeDir).toAbsolutePath().normalize();
        Path file = dir.resolve(fileName).normalize();
        if (!file.startsWith(dir) || !Files.isRegularFile(file)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "图片不存在");
        }
        try {
            byte[] bytes = Files.readAllBytes(file);
            String lower = fileName.toLowerCase(Locale.ROOT);
            String mime = lower.endsWith(".png") ? "image/png"
                    : lower.endsWith(".jpg") || lower.endsWith(".jpeg") ? "image/jpeg"
                    : lower.endsWith(".webp") ? "image/webp" : "application/octet-stream";
            return new LoadedImage(bytes, mime);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "读取图片失败");
        }
    }

    public String currentStoreDir() {
        BotImageGenProperties props = currentProps();
        return props != null ? props.storeDir() : "data/bot-images";
    }

    public record LoadedImage(byte[] bytes, String mimeType) {
    }

    private String savedFileName(BotImageGenProvider provider, BotImageGenProvider.ImageResult result,
                                 String prompt, Path storeDir) {
        if (provider instanceof LocalPlaceholderImageProvider local) {
            String saved = local.lastSavedFileName();
            if (saved != null && Files.isRegularFile(storeDir.resolve(saved))) {
                return saved;
            }
        }
        try {
            Files.createDirectories(storeDir);
            String ext = result.fileExt() == null || result.fileExt().isBlank()
                    ? "png" : result.fileExt().toLowerCase(Locale.ROOT);
            String base = "gen-" + TS.format(java.time.LocalDateTime.now());
            String fileName = base + "." + ext;
            Files.write(storeDir.resolve(fileName), result.bytes());
            String meta = JSONUtil.createObj()
                    .set("prompt", prompt)
                    .set("provider", provider.name())
                    .set("createdAt", System.currentTimeMillis())
                    .toString();
            Files.writeString(storeDir.resolve(base + ".json"), meta);
            return fileName;
        } catch (Exception e) {
            return null;
        }
    }

    private List<BotImageGalleryVO.Item> listItems(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<BotImageGalleryVO.Item> items = new ArrayList<>();
        try (Stream<Path> stream = Files.list(dir)) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> {
                        String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
                        return name.endsWith(".png") || name.endsWith(".jpg")
                                || name.endsWith(".jpeg") || name.endsWith(".webp");
                    })
                    .forEach(path -> {
                        try {
                            String fileName = path.getFileName().toString();
                            long size = Files.size(path);
                            long createdAt = Files.getLastModifiedTime(path).toMillis();
                            String prompt = readPrompt(dir, fileName);
                            items.add(new BotImageGalleryVO.Item(fileName, size, createdAt, prompt,
                                    "/api/bot/images/" + fileName));
                        } catch (Exception ignored) {
                            // 单文件读取失败跳过
                        }
                    });
        } catch (Exception e) {
            return List.of();
        }
        items.sort(Comparator.comparingLong(BotImageGalleryVO.Item::createdAt).reversed());
        return items;
    }

    private String readPrompt(Path dir, String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot <= 0) {
            return null;
        }
        Path sidecar = dir.resolve(fileName.substring(0, dot) + ".json");
        if (!Files.isRegularFile(sidecar)) {
            return null;
        }
        try {
            JSONObject json = JSONUtil.parseObj(Files.readString(sidecar));
            String prompt = json.getStr("prompt");
            return prompt == null || prompt.isBlank() ? null : prompt;
        } catch (Exception e) {
            return null;
        }
    }

    private BotImageGenProperties currentProps() {
        BotImageGenSettings settings = settingsProvider.getIfAvailable();
        return settings != null ? settings.current() : null;
    }

    private BotImageGenProvider resolveProvider(String providerName) {
        if (providerName == null || providerName.isBlank()) {
            return null;
        }
        return providersProvider.stream()
                .filter(p -> providerName.equals(p.name()))
                .findFirst().orElse(null);
    }
}
