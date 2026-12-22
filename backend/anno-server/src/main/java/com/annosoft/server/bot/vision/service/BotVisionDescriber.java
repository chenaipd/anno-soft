package com.annosoft.server.bot.vision.service;

import cn.hutool.http.Header;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import com.annosoft.onebot.client.OneBotClient;
import com.annosoft.server.bot.vision.config.BotVisionSettings;
import com.annosoft.server.bot.record.persistence.BotMessageLogEntity;
import com.annosoft.server.bot.record.persistence.BotMessageLogMapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Component;
import org.springframework.util.MimeType;
import org.springframework.util.MimeTypeUtils;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 图像理解转述（bot「看得懂」图的通道）：消息里的图片 CQ 码在收到时异步（独立虚拟线程，
 * 零阻塞收消息）下载字节 → deepseek-flash 视觉模型转述成一句话 → 内存缓存
 * （fileKey → 描述，同图只花一次 token，LRU 500 张）；群聊上下文渲染时把
 * {@code [CQ:image,…]} 换成「[图片: 描述]」（{@link #renderImage}），无描述退 [图片] 占位。
 * 表情类图片（{@link #isSticker} 元数据判定）跳过转述——无信息量不烧 token，
 * 上下文渲染侧整段剥除连占位都不留（用户拍板 2026-11-20）；截图/照片照常转述供 bot 发表看法。
 * <p>
 * 主对话模型 deepseek-chat 不支持图片输入（route B 拍板：主脑不动、独立视觉转述），
 * 转述文本进上下文即是全部视觉能力；转述失败只影响该图显示为 [图片]，不阻断收消息/回复。
 * flash 是推理模型：单图 ≈1600 token（图片 ~900 + 输出大头是 reasoning，2026-11-13 实测
 * reasoning 677 + 正式回答 ~25），缓存命中后零；异步执行不占回复链路，群图低频日增 token 万级内。
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "anno.vision", name = "enabled", havingValue = "true")
@ConditionalOnBooleanProperty(prefix = "anno.onebot", name = "enabled")
public class BotVisionDescriber {

    private static final String DESCRIBE_PROMPT =
            "用一句不超过 30 字的中文描述这张图片的内容（QQ 群聊里的图：可能是表情包、截图、照片或梗图）。"
                    + "只输出描述本身，不要任何前缀或解释。";

    /**
     * CQ image 段整体（参数区一段抓出后自行解析 file/url）
     */
    private static final Pattern CQ_IMAGE = Pattern.compile("\\[CQ:image,([^]]*)]");

    /**
     * CQ 码参数值（值内逗号编码为 &#44;，参数以逗号或段尾结束）
     */
    private static final Pattern PARAM = Pattern.compile("(\\w+)=([^,\\]]+)");

    /**
     * 单图字节上限：flash 内联上限 32MiB（官方文档），10MB 防异常响应足够
     */
    private static final long MAX_IMAGE_BYTES = 10 * 1024 * 1024L;

    /**
     * 描述缓存上限（张）：LRU 淘汰；重启缓存清空，图片被再次看到时按需重新转述
     */
    private static final int MAX_CACHE = 500;

    private final ChatClient chatClient;
    private final BotVisionSettings settings;
    private final BotMessageLogMapper messageLogMapper;
    private final OneBotClient oneBotClient;

    /**
     * fileKey → 一句话描述；synchronized LRU（读多写少，锁竞争可忽略）
     */
    private final Map<String, String> cache = Collections.synchronizedMap(new LinkedHashMap<>(128, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > MAX_CACHE;
        }
    });

    /**
     * 正在转述的 fileKey（并发同图只转述一次，重复到达直接跳过）
     */
    private final ConcurrentHashMap<String, Boolean> inFlight = new ConcurrentHashMap<>();

    /**
     * 首次成功转述的原始返回值已打印（联调观察 flash 原始输出格式；后续每次只打 sanitize 后的 desc）
     */
    private final AtomicBoolean firstRawLogged = new AtomicBoolean();

    public BotVisionDescriber(ChatClient.Builder chatClientBuilder, BotVisionSettings settings,
                              BotMessageLogMapper messageLogMapper, OneBotClient oneBotClient) {
        this.chatClient = chatClientBuilder.build();
        this.settings = settings;
        this.messageLogMapper = messageLogMapper;
        this.oneBotClient = oneBotClient;
    }

    /**
     * 从消息文本发现图片并异步转述（消息入口调用；解析零开销、转述独立线程）。
     * 同图（file_key 相同 = 同一张图）已缓存或转述中则跳过
     */
    public void observe(String content) {
        if (content == null || !content.contains("[CQ:image")) {
            return;
        }
        Matcher matcher = CQ_IMAGE.matcher(content);
        while (matcher.find()) {
            String params = matcher.group(1);
            if (isSticker(params)) {
                continue; // 表情类无信息量：不下载不转述（上下文渲染侧同样整段剥除）
            }
            String file = param(params, "file");
            String url = param(params, "url");
            if (file == null || url == null || file.length() > 128
                    || file.contains("/") || file.contains("\\") || file.contains("..")
                    || cache.containsKey(file)
                    || inFlight.putIfAbsent(file, true) != null) {
                continue;
            }
            Thread.ofVirtual().name("vision-").start(() -> {
                try {
                    describe(file, unescapeCq(url));
                } finally {
                    inFlight.remove(file);
                }
            });
        }
    }

    /**
     * 上下文渲染用：CQ image 参数区 → 「[图片: 描述]」（有转述）或「[图片]」（无/未完成）。
     * 纯内存读，决策路径零阻塞
     */
    public String renderImage(String params) {
        String file = param(params, "file");
        String desc = file == null ? null : cache.get(file);
        return desc == null ? "[图片]" : "[图片: " + desc + "]";
    }

    /**
     * 表情类图片判定（元数据零成本，用 QQ 自己的分类字段；2026-11-20 库内 154 条真实 CQ 码实证）：
     * sub_type 非 0（1=动画表情、7=商城表情）或 summary 非空（兜住缺 sub_type 的变体上报与
     * 商城表情的任意配文）。扩展名/大小不可靠——50 条动画表情里 44 条以 .jpg 上报、体积与截图重叠。
     * 静态纯函数：上下文渲染侧（BotGroupChatStore）在 vision 关闭时同样调用，剥除不依赖本模块开关。
     * 已知误伤：sub_type=0 但带 summary=[图片] 的极少数普通图（实测 1/154）会被当表情剥除，可接受
     */
    public static boolean isSticker(String params) {
        String subType = param(params, "sub_type");
        if (subType != null && !"0".equals(subType)) {
            return true;
        }
        String summary = param(params, "summary");
        return summary != null && !summary.isBlank();
    }

    private void describe(String fileKey, String url) {
        try {
            byte[] bytes = download(fileKey, url);
            if (bytes == null) {
                return;
            }
            String desc = chatClient.prompt()
                    // Spring AI 2.0 坑：options() 收 Builder 本身（不 .build()）；model 按请求覆盖为视觉模型。
                    // 输出上限先不设（用户拍板 2026-11-13）：flash 是推理模型，reasoning 长度不可控
                    // （实测 677 tokens），设小了 content 会为空——先交给 API 默认，成本异常再收
                    .options(ChatOptions.builder().model(settings.current().model()))
                    .user(user -> user.text(DESCRIBE_PROMPT).media(sniffMime(bytes), new ByteArrayResource(bytes)))
                    .call()
                    .content();
            if (desc == null || desc.isBlank()) {
                // flash 是推理模型：实测 reasoning 占输出大头，maxTokens 不够时 content 为空且无异常
                // （2026-11-13 实测 100 → 空、800 → 回答正常，reasoning_tokens=677），空内容必须留痕
                log.warn("[vision] 转述返回空内容(推理可能耗尽 maxTokens): fileKey={}", fileKey);
                return;
            }
            if (firstRawLogged.compareAndSet(false, true)) {
                log.info("[vision] 首次转述原始返回值: {}", desc);
            }
            String clean = sanitize(desc);
            cache.put(fileKey, clean);
            log.info("[vision] 图片已转述: fileKey={}, desc={}", fileKey, clean);
            backfillMessageLog(fileKey, clean);
        } catch (Exception e) {
            log.warn("[vision] 图片转述失败(上下文显示[图片]): fileKey={}", fileKey, e);
        }
    }

    /**
     * 回填消息库：图片消息落库时描述还不存在（转述是异步的），完成后按 content 里的
     * fileKey 反查消息行补 image_desc——不回填查库追溯就不知道图片是什么。
     * 只填空行：多图消息取首张、重启重转述不重复；失败只记日志（列未加/库抖动不影响链路）
     */
    private void backfillMessageLog(String fileKey, String desc) {
        try {
            long rows = messageLogMapper.update(null, new UpdateWrapper<BotMessageLogEntity>()
                    .set("image_desc", desc)
                    .apply("content LIKE CONCAT('%', {0}, '%')", fileKey)
                    .apply("(image_desc IS NULL OR image_desc = '')"));
            if (rows > 0) {
                log.info("[vision] 描述已回填消息库: fileKey={}, rows={}", fileKey, rows);
            }
        } catch (Exception e) {
            log.warn("[vision] 描述回填消息库失败(检查 image_desc 列是否存在): fileKey={}", fileKey, e);
        }
    }

    /**
     * 直链带时效签名 rkey，NapCat 轮换不及时时事件里的直链天生 400（2026-11-14 实测）。
     * 下载失败后按 file 名经 get_image 换新鲜 URL 重试一次，仍失败（撤回/超期图）才放弃
     */
    private byte[] download(String fileKey, String url) {
        byte[] bytes = fetch(url);
        if (bytes == null) {
            String fresh = oneBotClient.getImageUrl(fileKey);
            if (fresh != null && !fresh.equals(url)) {
                bytes = fetch(fresh);
            }
        }
        return bytes;
    }

    /**
     * 单次 GET（Referer 是老 qpic 时代的下载保险，对 NTQQ 端点无害）：非 200/超限/异常一律 null
     */
    private byte[] fetch(String url) {
        try (HttpResponse resp = HttpUtil.createGet(url)
                .header(Header.REFERER, "https://image.qq.com/")
                .timeout(10_000).execute()) {
            if (!resp.isOk()) {
                log.warn("[vision] 图片下载非 200: status={}, url={}", resp.getStatus(), abbreviate(url));
                return null;
            }
            String length = resp.header(Header.CONTENT_LENGTH);
            if (length != null && Long.parseLong(length) > MAX_IMAGE_BYTES) {
                return null;
            }
            byte[] bytes = resp.bodyBytes();
            if (bytes.length == 0 || bytes.length > MAX_IMAGE_BYTES) {
                return null;
            }
            return bytes;
        } catch (Exception e) {
            log.warn("[vision] 图片下载失败: {}", abbreviate(url), e);
            return null;
        }
    }

    /**
     * 按魔数判 MIME（flash 实际按文件内容判格式，此标签仅满足 data URL 规范）
     */
    private static MimeType sniffMime(byte[] bytes) {
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8) {
            return MimeTypeUtils.IMAGE_JPEG;
        }
        if (bytes.length >= 8 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P') {
            return MimeTypeUtils.IMAGE_PNG;
        }
        if (bytes.length >= 6 && bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F') {
            return MimeTypeUtils.IMAGE_GIF;
        }
        if (bytes.length >= 12 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return MimeType.valueOf("image/webp");
        }
        return MimeTypeUtils.IMAGE_JPEG;
    }

    /**
     * 描述进上下文前清掉中括号/换行（避免破坏渲染格式），截 60 字兜底
     */
    private static String sanitize(String desc) {
        String clean = desc.replace('[', '（').replace(']', '）')
                .replaceAll("\\s+", " ").strip();
        return clean.length() <= 60 ? clean : clean.substring(0, 60) + "…";
    }

    private static String param(String params, String name) {
        Matcher matcher = PARAM.matcher(params);
        while (matcher.find()) {
            if (matcher.group(1).equals(name)) {
                return matcher.group(2);
            }
        }
        return null;
    }

    private static String unescapeCq(String value) {
        return value.replace("&#93;", "]")
                .replace("&#91;", "[")
                .replace("&#44;", ",")
                .replace("&amp;", "&");
    }

    private static String abbreviate(String url) {
        return url.length() <= 80 ? url : url.substring(0, 80) + "…";
    }
}
