package com.annosoft.server.bot.imagegen.service;

import cn.hutool.json.JSONUtil;
import com.annosoft.server.bot.imagegen.config.BotImageGenSettings;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 本地占位图提供方（anno.imagegen.provider=local）：零 API 零费用，阶段一联调/演示用——
 * BufferedImage 把 prompt 画成占位卡（深色底 + 双色条 + prompt 折行 + 时间戳），
 * 字节落盘 {@code storeDir} 便于查看后以 bytes 形态返回（发送侧转 base64://）。
 * <p>
 * 保留价值：①无 key 环境端到端验证画图全链路；②作为多供应商切换的真实第二实现
 * （provider: local ↔ qwen 一行切换）。中文渲染按平台字体族择优（macOS 为 PingFang SC），
 * 绘制任何异常按契约返回 null（调用方落库失败，不影响已发出的文字）。
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "anno.imagegen", name = "enabled", havingValue = "true")
public class LocalPlaceholderImageProvider implements BotImageGenProvider {

    private static final int SIZE = 1024;
    private static final int MARGIN = 80;
    private static final int MAX_PROMPT_CHARS = 200;
    private static final int MAX_LINES = 12;
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    private final BotImageGenSettings settings;
    /** 中文字体懒加载缓存（字体族枚举开销大，首次绘制时取一次） */
    private volatile Font font;
    /** 本次 generate 落盘的文件名（预览接口取回刚生成的文件；同线程读取，用完可忽略） */
    private final ThreadLocal<String> lastSavedFile = new ThreadLocal<>();

    public LocalPlaceholderImageProvider(BotImageGenSettings settings) {
        this.settings = settings;
    }

    @Override
    public String name() {
        return "local";
    }

    @Override
    public ImageResult generate(String prompt) {
        lastSavedFile.remove();
        try {
            byte[] bytes = render(prompt);
            saveQuietly(bytes, prompt);
            return new ImageResult(null, bytes, "png");
        } catch (Exception e) {
            log.warn("占位图绘制失败: prompt={}", abbreviate(prompt), e);
            return null;
        }
    }

    /**
     * 最近一次 generate 落盘的文件名（仅同线程调用有效；落盘失败为 null）
     */
    public String lastSavedFileName() {
        return lastSavedFile.get();
    }

    private byte[] render(String prompt) throws Exception {
        BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(0x1A1A2E));
            g.fillRect(0, 0, SIZE, SIZE);
            g.setColor(new Color(0xFF2E63));
            g.fillRect(0, 0, SIZE, 14); // anon 粉顶条
            g.setColor(new Color(0x4D9DE0));
            g.fillRect(0, SIZE - 14, SIZE, 14); // soyo 蓝底条
            g.setColor(Color.WHITE);
            g.setFont(headingFont());
            g.drawString("AI 占位图（provider=local）", MARGIN, 160);
            g.setFont(font());
            FontMetrics metrics = g.getFontMetrics();
            int lineHeight = metrics.getHeight() + 8;
            int y = 160 + 72;
            for (String line : wrap(prompt, metrics)) {
                g.drawString(line, MARGIN, y);
                y += lineHeight;
            }
            g.setColor(new Color(0x9A9AB0));
            g.drawString(TS.format(LocalDateTime.now()), MARGIN, SIZE - MARGIN);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    /** 中文按字体宽度逐字折行（超行数截断末行加省略号；超长 prompt 先截 200 字） */
    private List<String> wrap(String prompt, FontMetrics metrics) {
        String text = prompt.length() > MAX_PROMPT_CHARS ? prompt.substring(0, MAX_PROMPT_CHARS) + "…" : prompt;
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            current.append(text.charAt(i));
            if (metrics.stringWidth(current.toString()) > SIZE - MARGIN * 2) {
                lines.add(current.substring(0, current.length() - 1));
                current.setLength(0);
                current.append(text.charAt(i));
            }
        }
        if (!current.isEmpty()) {
            lines.add(current.toString());
        }
        if (lines.size() > MAX_LINES) {
            List<String> kept = new ArrayList<>(lines.subList(0, MAX_LINES - 1));
            kept.add("……");
            return kept;
        }
        return lines;
    }

    /** 中文字体择优：PingFang SC（macOS）→ 黑体族 → 逻辑 SansSerif 兜底 */
    private Font font() {
        Font f = font;
        if (f == null) {
            synchronized (this) {
                if (font == null) {
                    font = resolveFont(40f, Font.PLAIN);
                }
                f = font;
            }
        }
        return f;
    }

    private Font headingFont() {
        return resolveFont(52f, Font.BOLD);
    }

    private static Font resolveFont(float size, int style) {
        List<String> families = List.of(GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getAvailableFontFamilyNames());
        for (String name : List.of("PingFang SC", "Hiragino Sans GB", "STHeiti")) {
            if (families.contains(name)) {
                return new Font(name, style, 1).deriveFont(size);
            }
        }
        return new Font(Font.SANS_SERIF, style, 1).deriveFont(size);
    }

    /** 落盘 best-effort：查看/排障/画廊用（png + 同名 json 记录 prompt），失败不影响返回字节（发送不依赖文件） */
    private void saveQuietly(byte[] bytes, String prompt) {
        try {
            Path dir = Path.of(settings.current().storeDir());
            Files.createDirectories(dir);
            String base = "gen-" + TS.format(LocalDateTime.now());
            Path png = dir.resolve(base + ".png");
            Files.write(png, bytes);
            String meta = JSONUtil.createObj()
                    .set("prompt", prompt)
                    .set("provider", name())
                    .set("createdAt", System.currentTimeMillis())
                    .toString();
            Files.writeString(dir.resolve(base + ".json"), meta);
            lastSavedFile.set(png.getFileName().toString());
        } catch (Exception e) {
            log.warn("占位图落盘失败(不影响发送): prompt={}", abbreviate(prompt), e);
        }
    }

    private static String abbreviate(String text) {
        return text.length() <= 80 ? text : text.substring(0, 80) + "…";
    }
}
