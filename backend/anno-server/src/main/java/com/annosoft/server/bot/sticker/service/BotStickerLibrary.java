package com.annosoft.server.bot.sticker.service;

import cn.hutool.http.Header;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import com.annosoft.onebot.client.OneBotClient;
import com.annosoft.server.bot.groupchat.config.GroupChatSettings;
import com.annosoft.server.bot.sticker.persistence.BotStickerEntity;
import com.annosoft.server.bot.sticker.persistence.BotStickerMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.annosoft.server.bot.groupchat.service.BotGroupChatStore;
import com.annosoft.server.bot.BotTypingPauser;
import com.annosoft.server.bot.record.service.BotMessageRecorder;

/**
 * 表情库（收/选/发一体，bot 发图片的唯一通道）：
 * <ul>
 *   <li>收集：消息里的 image CQ 码只收动画表情（sub_type=1 或 summary=[动画表情]，普通
 *       照片/截图/聊天图不进库）upsert 表——新表情入库、老表情刷新直链并累计次数；
 *       调用方在消息入口触发，异常自吞不阻断主链路；</li>
 *   <li>字节缓存：直链 rkey 有效期实测远短于 sticker-fresh-days 窗口，过期后发送 403 等于
 *       表情白丢——收集时（直链此刻必然新鲜）异步把字节落盘 {@code sticker-store-dir}；
 *       发送时本地字节转 base64:// 塞进请求体：QQ.app 启用 App Sandbox，沙箱文件白名单不含
 *       项目 data/ 目录，{@code file://} 会被 NapCat 读文件 EPERM 拒绝（实测 2026-11-13），
 *       base64 让 NapCat 从请求体拿字节、完全不碰文件系统，与沙箱无关；无缓存/读失败退回直链；</li>
 *   <li>决策拆分：AI 回复里的 [STICKER] 标记 → （纯文本, 表情 CQ 或 null）；库空/窗口内
 *       无「有本地字节」的表情（只选有缓存的，见 {@link #pickFresh}）自然降级纯文本；</li>
 *   <li>补发：表情在文字回复发送成功后作为独立第二条消息发出（用户拍板的策略）——
 *       发送失败只记日志/落库 failed，不影响已发出的文字；不额外过闸门（文字回复已记账），
 *       但成功后记 own-message（可被回复触发）并回写保鲜。</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "anno.onebot", name = "enabled", havingValue = "true")
public class BotStickerLibrary {

    /**
     * AI 表达「想配个表情」的标记（回复末尾单独一行，见 DEFAULT_GROUP_PROMPT 规则）
     */
    private static final Pattern STICKER_MARKER =
            Pattern.compile("\\[STICKER]", Pattern.CASE_INSENSITIVE);

    /**
     * CQ image 段整体（参数区一段抓出后自行解析 summary/url/file）
     */
    private static final Pattern CQ_IMAGE = Pattern.compile("\\[CQ:image,([^]]*)]");

    /**
     * CQ 码参数值（值内逗号编码为 &#44;，参数以逗号或段尾结束）
     */
    private static final Pattern PARAM = Pattern.compile("(\\w+)=([^,\\]]+)");

    /**
     * 动画表情的 summary 原值（老版 NapCat 无 sub_type 参数时的识别特征）
     */
    private static final String ANIMATED_SUMMARY = "[动画表情]";

    /**
     * NapCat image CQ 的 sub_type=1 即动画表情（普通图片为 0/7 或缺失，实测 2026-11-13）
     */
    private static final String SUB_TYPE_STICKER = "1";

    /**
     * 单图字节上限：正常表情/图片 ≤2MB，10MB 只是防异常响应的兜底
     */
    private static final long MAX_STICKER_BYTES = 10 * 1024 * 1024L;

    private final BotStickerMapper mapper;
    private final OneBotClient oneBotClient;
    private final BotMessageRecorder recorder;
    private final BotGroupChatStore store;
    private final GroupChatSettings settings;

    public BotStickerLibrary(BotStickerMapper mapper, OneBotClient oneBotClient,
                             BotMessageRecorder recorder, BotGroupChatStore store,
                             GroupChatSettings settings) {
        this.mapper = mapper;
        this.oneBotClient = oneBotClient;
        this.recorder = recorder;
        this.store = store;
        this.settings = settings;
    }

    /**
     * 缓存目录每次解析（配置中心热改 sticker-store-dir 即时跟随，Path.of 开销可忽略）
     */
    private Path storeDir() {
        return Path.of(settings.current().stickerStoreDir());
    }

    /** 拆分结果：text 为剥标记后的纯文本（发文字消息用）；sticker 为 null 表示本次不发表情（发送形态在补发时构建） */
    public record ReplyWithSticker(String text, BotStickerEntity sticker) {
    }

    /**
     * 拆分 AI 回复：剥 [STICKER] 标记（大小写不敏感、可多处）→ 从库选一张新鲜表情。
     * 表情选取失败（库空/窗口内无）降级为纯文本；正文剥空则视为整条沉默（cq 置 null）
     */
    public ReplyWithSticker split(String reply) {
        if (reply == null || !reply.contains("[")) {
            return new ReplyWithSticker(reply, null);
        }
        Matcher matcher = STICKER_MARKER.matcher(reply);
        boolean wants = matcher.find();
        String text = wants ? STICKER_MARKER.matcher(reply).replaceAll("").strip() : reply;
        if (!wants || text.isBlank()) {
            return new ReplyWithSticker(text, null);
        }
        return new ReplyWithSticker(text, pickFresh());
    }

    /**
     * 文字回复成功后补发表情消息（独立第二条）。dryRun 沿用调试约定：只打日志/落库 dry_run。
     * 表情属文字回复的附属消息，不重复过闸门/记账；发送成功回写保鲜 + 记 own-message。
     * 落库统一用直链形态 CQ——base64 形态单张 MB 级，不能进消息表
     */
    public void sendCompanion(long groupId, long selfId, BotStickerEntity sticker, boolean dryRun) {
        String recordCq = buildUrlCq(sticker);
        if (dryRun) {
            store.appendAssistant(groupId, "[动画表情]");
            recorder.recordGroupOut(selfId, groupId, recordCq, 0, BotMessageRecorder.STATUS_DRY_RUN);
            log.info("[dry-run] 动画表情未发送: groupId={}", groupId);
            return;
        }
        BotTypingPauser.beforeSticker(); // 文字发出后翻表情包的时间；dry-run 不延迟
        Long messageId = oneBotClient.sendGroupMsg(groupId, buildSendCq(sticker));
        if (messageId == null) {
            recorder.recordGroupOut(selfId, groupId, recordCq, 0, BotMessageRecorder.STATUS_FAILED);
            log.warn("动画表情发送失败: groupId={}", groupId);
            return;
        }
        store.rememberOwnMessage(groupId, messageId);
        store.appendAssistant(groupId, "[动画表情]");
        recorder.recordGroupOut(selfId, groupId, recordCq, messageId, BotMessageRecorder.STATUS_OK);
        rememberSent(sticker, groupId); // 发送成功 = 表情在群里活着，回写保鲜
        log.info("动画表情已补发: groupId={}, messageId={}", groupId, messageId);
    }

    /**
     * 从消息文本收集动画表情（普通照片/截图/聊天图不收；私聊/群聊入口各自触发；转发内嵌的
     * 不收集——展开文本已无 CQ 码）。动画表情判定见 {@link #isAnimatedSticker}。异常自吞：
     * 收集是旁路数据积累，不阻断消息主链路
     */
    public void collect(String content, String sessionType, long chatId) {
        if (content == null || !content.contains("[CQ:image")) {
            return;
        }
        try {
            Matcher matcher = CQ_IMAGE.matcher(content);
            while (matcher.find()) {
                String params = matcher.group(1);
                if (!isAnimatedSticker(params)) {
                    continue;
                }
                String url = param(params, "url");
                String file = param(params, "file");
                if (url == null || file == null) {
                    continue;
                }
                mapper.upsertFromEvent(file, summaryOf(params), unescapeCq(url),
                        sessionType + ":" + chatId);
                downloadAsync(file, unescapeCq(url)); // 直链此刻最新鲜，落一份字节免疫 rkey 过期
            }
        } catch (Exception e) {
            log.error("动画表情收集失败: sessionType={}, chatId={}", sessionType, chatId, e);
        }
    }

    /**
     * 直链字节本地缓存（fire-and-forget，独立虚拟线程不占消息链路）：已缓存的图跳过
     * （file_key 相同 = 同一张图，rkey 变化不产生新字节）。失败只记日志——发送时仍有
     * url 兜底路径，字节缓存是增强不是依赖
     */
    private void downloadAsync(String fileKey, String url) {
        if (!isSafeFileName(fileKey) || Files.exists(storeDir().resolve(fileKey))) {
            return;
        }
        Thread.ofVirtual().name("sticker-dl-").start(() -> {
            try {
                Files.createDirectories(storeDir());
                Path target = storeDir().resolve(fileKey);
                if (Files.exists(target)) {
                    return; // 并发同图：慢的那个丢弃
                }
                downloadTo(fileKey, url, target);
            } catch (Exception e) {
                log.warn("表情字节缓存失败(发送时退回直链): fileKey={}", fileKey, e);
            }
        });
    }

    private void downloadTo(String fileKey, String url, Path target) throws IOException {
        Path tmp = Files.createTempFile(storeDir(), "dl-", ".part");
        try {
            byte[] bytes = fetch(fileKey, url);
            if (bytes == null) {
                // 直链 rkey 时效失效即天生 400（NapCat 轮换不及时，2026-11-14 实测）：
                // 按 file 名经 get_image 换新鲜 URL 重试一次，仍失败放弃（发送侧有直链兜底）
                String fresh = oneBotClient.getImageUrl(fileKey);
                if (fresh != null && !fresh.equals(url)) {
                    bytes = fetch(fileKey, fresh);
                }
            }
            if (bytes == null) {
                return;
            }
            Files.write(tmp, bytes);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp); // 成功的 move 已带走 tmp，这里清失败残留
        }
    }

    /** 单次 GET（Referer 是老 qpic 时代的下载保险，对 NTQQ 端点无害）：非 200/超限/异常一律 null */
    private byte[] fetch(String fileKey, String url) {
        try (HttpResponse resp = HttpUtil.createGet(url)
                .header(Header.REFERER, "https://image.qq.com/")
                .timeout(10_000).execute()) {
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
            return bytes;
        } catch (Exception e) {
            log.warn("表情字节下载失败(发送时退回直链): fileKey={}", fileKey, e);
            return null;
        }
    }

    /** file_key 是 QQ 的 hash 文件名；防路径穿越，非常规名直接视为无本地缓存 */
    private static boolean isSafeFileName(String fileKey) {
        return fileKey != null && fileKey.length() <= 128
                && !fileKey.contains("/") && !fileKey.contains("\\") && !fileKey.contains("..");
    }

    private Path localFile(String fileKey) {
        if (!isSafeFileName(fileKey)) {
            return null;
        }
        Path path = storeDir().resolve(fileKey);
        return Files.exists(path) ? path : null;
    }

    /** 管理页删除库行时同步清掉本地字节（行与文件保持一致）；失败只记日志不影响删除 */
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

    /**
     * 动画表情判定（实测 2026-11-13）：现版 NapCat 动画表情带 sub_type=1（普通图片为 0/7
     * 或缺失），老版无 sub_type 但 summary=[动画表情]——两特征任一命中即收
     */
    private static boolean isAnimatedSticker(String params) {
        if (SUB_TYPE_STICKER.equals(param(params, "sub_type"))) {
            return true;
        }
        String summary = param(params, "summary");
        return summary != null && ANIMATED_SUMMARY.equals(unescapeCq(summary));
    }

    /** 图片描述：CQ summary 原值（动画表情固定「动画表情」、商城表情为表情名），空则 null（发送不带 summary 参数） */
    private static String summaryOf(String params) {
        String summary = param(params, "summary");
        if (summary == null || summary.isBlank()) {
            return null;
        }
        String text = unescapeCq(summary).strip();
        return text.isEmpty() ? null : text;
    }

    /**
     * 加权随机选一张新鲜表情（hit_count 加权：常用表情更常被选，像真人习惯）。
     * 候选 = 保鲜窗口内 + 有本地字节：base64 发送只认本地字节，无缓存表情的直链多已随
     * rkey 轮换死亡，选中即注定失败（实测 2026-11-13：窗口 8 张 1 张无缓存却占最高权重，
     * 2/9≈22% 的补发会抽中它；重新被发送时会落缓存自然回到池里）；缓存池空降级不发
     */
    private BotStickerEntity pickFresh() {
        try {
            List<BotStickerEntity> fresh = mapper.selectFresh(
                    LocalDateTime.now().minusDays(settings.current().stickerFreshDays())).stream()
                    .filter(s -> localFile(s.getFileKey()) != null)
                    .toList();
            if (fresh.isEmpty()) {
                return null;
            }
            long total = fresh.stream().mapToLong(s -> s.getHitCount() == null ? 1 : s.getHitCount()).sum();
            long roll = ThreadLocalRandom.current().nextLong(total);
            for (BotStickerEntity sticker : fresh) {
                roll -= sticker.getHitCount() == null ? 1 : sticker.getHitCount();
                if (roll < 0) {
                    return sticker;
                }
            }
            return fresh.getLast();
        } catch (Exception e) {
            log.error("动画表情选取失败，降级纯文本", e);
            return null;
        }
    }

    /**
     * 发送用 CQ 码：优先本地字节转 base64://（NapCat 从请求体拿字节，不碰文件系统——QQ.app
     * 沙箱会让 file:// 读项目 data/ 目录 EPERM）；无缓存/读失败退回直链。
     * summary 只在直链形态带（群里显示成表情而非图片），base64 形态上传后摘要由服务端重新生成
     */
    private String buildSendCq(BotStickerEntity sticker) {
        Path local = localFile(sticker.getFileKey());
        if (local != null) {
            try {
                return "[CQ:image,file=base64://" + Base64.getEncoder().encodeToString(Files.readAllBytes(local)) + "]";
            } catch (IOException e) {
                log.warn("本地表情字节读取失败，退回直链发送: fileKey={}", sticker.getFileKey(), e);
            }
        }
        return buildUrlCq(sticker);
    }

    /** 直链形态 CQ（轻量，落库/展示用；也是无本地缓存时的发送形态） */
    private String buildUrlCq(BotStickerEntity sticker) {
        StringBuilder cq = new StringBuilder("[CQ:image,file=").append(escapeCq(sticker.getFileKey()));
        if (sticker.getSummary() != null && !sticker.getSummary().isBlank()) {
            cq.append(",summary=").append(escapeCq(sticker.getSummary()));
        }
        return cq.append(",url=").append(escapeCq(sticker.getUrl())).append(']').toString();
    }

    /**
     * 保鲜回写：base64 形态的 CQ 不带 file/url 元数据（喂 collect 会造出 file_key=base64://…
     * 垃圾行），直接用库里实体回写；直链形态发送成功 = 直链此刻可用，顺手补一份字节缓存
     */
    private void rememberSent(BotStickerEntity sticker, long groupId) {
        try {
            mapper.upsertFromEvent(sticker.getFileKey(), sticker.getSummary(), sticker.getUrl(), "group:" + groupId);
            downloadAsync(sticker.getFileKey(), sticker.getUrl());
        } catch (Exception e) {
            log.warn("表情保鲜回写失败: fileKey={}", sticker.getFileKey(), e);
        }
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

    private static String escapeCq(String value) {
        return value.replace("&", "&amp;")
                .replace("[", "&#91;")
                .replace("]", "&#93;")
                .replace(",", "&#44;");
    }
}
