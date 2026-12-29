package com.annosoft.server.bot.autostart.service;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.annosoft.onebot.config.OneBotProperties;
import com.annosoft.server.bot.autostart.config.BotAutoStartProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * QQ 登录控制台提示：后端控制台看不到 LLBot 的输出（子进程日志落盘孤儿化），
 * 需要扫码时没人知道要去哪里扫。本组件由 {@link BotAutoStarter} 在协议端拉起/已运行时启动，
 * 后台虚拟线程 tail {@code data/autostart/<log-name>.log} 并定时探测 get_login_info：
 * <ul>
 *   <li>发现 LLBot 打出二维码块 + 二维码图片/网址时，把 WebUI 登录页、图片路径、二维码网址与
 *       终端二维码（原样 ANSI 块）直接打印到后端控制台；二维码过期会自动刷新并重打；</li>
 *   <li>LLBot 连续过期停止自动刷新时，提示打开 WebUI 登录页手动刷新二维码；</li>
 *   <li>探测到登录成功打印一次提示；运行期间被顶下线也会重新提示扫码（tail 线程随进程常驻，
 *       开销仅本地文件增量读 + 本地 get_login_info 探测）；</li>
 *   <li>后端重启时 LLBot 若已在等待扫码（孤儿进程存活），从日志尾部恢复最近一次二维码提示。</li>
 * </ul>
 * 控制台提示直接走 System.out（不走 SLF4J 前缀），保证终端二维码的 ANSI 块与换行不被日志格式打散。
 */
@Slf4j
@Component
public class BotLoginConsoleNotifier {

    private static final String LOG_DIR = "data/autostart";
    private static final String DEFAULT_WEBUI_URL = "http://127.0.0.1:3080/";
    private static final long POLL_INTERVAL_MS = 400;
    private static final long PROBE_INTERVAL_MS = 3000;
    private static final long PROBE_INTERVAL_LOGGED_IN_MS = 60_000;
    private static final long PROBE_TIMEOUT_MS = 3000;
    private static final int TAIL_READ_LIMIT = 256 * 1024;
    private static final int READ_CHUNK_LIMIT = 512 * 1024;

    private static final Pattern ANSI = Pattern.compile("\u001B\\[[0-9;?]*[ -/]*[@-~]");
    private static final Pattern WEBUI_STARTED = Pattern.compile("Webui 服务器已启动\\s+([^\\s]+)");
    private static final Pattern UIN_PATTERN = Pattern.compile("(?:Specified login uin:|\\bUIN:)\\s*(\\d+)");
    private static final String WEBUI_URL_MARK = "WebUI 地址：";
    private static final String QR_HEADER_MARK = "请使用手机QQ扫描二维码登录";
    private static final String QR_EXPIRED_MARK = "二维码已过期";
    private static final String QR_STOP_MARK = "停止自动刷新";
    private static final String QR_STOP_ALT_MARK = "仍未登录";
    private static final String QR_PNG_MARK = "二维码文件已保存:";
    private static final String QR_URL_MARK = "二维码网址:";

    /**
     * 供系统健康页读取的最新登录态快照（二维码刷新/过期/登录成功/掉线时更新）
     */
    public record LoginSnapshot(boolean loggedIn, String accountQq, String webuiUrl, String pngPath,
                                String qrUrl, long qrAt, boolean expired, boolean stopped) {
    }

    private final BotAutoStartProperties props;
    private final ObjectProvider<OneBotProperties> onebotProps;
    private final AtomicBoolean started = new AtomicBoolean(false);
    private volatile LoginSnapshot snapshot;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(PROBE_TIMEOUT_MS))
            .build();

    public BotLoginConsoleNotifier(BotAutoStartProperties props,
                                   ObjectProvider<OneBotProperties> onebotProps) {
        this.props = props;
        this.onebotProps = onebotProps;
    }

    /**
     * 本次后端刚拉起 LLBot：从拉起前日志大小开始增量读取，新出现的二维码提示会被打印
     */
    public void startAfterLaunch(long offsetBeforeLaunch) {
        start(false, offsetBeforeLaunch);
    }

    /**
     * LLBot 已在运行（后端重启时孤儿进程存活）：先检查登录态与日志尾部最近一次二维码状态再持续监听
     */
    public void startExisting() {
        start(true, 0L);
    }

    /**
     * 最新登录态快照；组件尚未开始监听（自动拉起关闭）或尚未探测到状态时为 null
     */
    public LoginSnapshot snapshot() {
        return snapshot;
    }

    /**
     * 当前已知的 LLBot WebUI 地址（尚未从日志解析到或快照为空时用默认 3080）
     */
    public String webuiUrl() {
        LoginSnapshot snap = snapshot;
        return snap != null && snap.webuiUrl() != null && !snap.webuiUrl().isBlank()
                ? snap.webuiUrl() : DEFAULT_WEBUI_URL;
    }

    private void start(boolean inspectTailFirst, long initialOffset) {
        if (!props.enabled() || !props.bot().enabled()) {
            return;
        }
        if (!started.compareAndSet(false, true)) {
            return;
        }
        Thread.ofVirtual().name("bot-login-console").start(() -> runLoop(inspectTailFirst, initialOffset));
    }

    private void runLoop(boolean inspectTailFirst, long initialOffset) {
        Path logFile = Path.of(LOG_DIR, props.bot().logName() + ".log");
        ConsoleContext ctx = new ConsoleContext();
        ctx.accountQq = accountFromArgs();
        PromptParser parser = new PromptParser();

        OneBotProperties onebot = onebotProps.getIfAvailable();
        long lastProbeAt = 0L;
        if (onebot != null) {
            lastProbeAt = System.currentTimeMillis();
            LoginProbe probe = probe(onebot);
            if (probe.loggedIn()) {
                ctx.loggedIn = true;
                if (probe.userId() != null) {
                    ctx.accountQq = String.valueOf(probe.userId());
                }
                snapshotLoggedIn(ctx);
            }
        }

        long position = Math.max(0L, initialOffset);
        if (inspectTailFirst) {
            position = inspectExisting(logFile, ctx, parser);
        }

        while (!Thread.currentThread().isInterrupted()) {
            try {
                if (Files.exists(logFile)) {
                    long size = Files.size(logFile);
                    if (size < position) {
                        // 日志被截断/重建：从头再读
                        position = 0L;
                        parser.resetStream();
                    }
                    if (size > position) {
                        int readLen = (int) Math.min(size - position, READ_CHUNK_LIMIT);
                        byte[] chunk = readBytes(logFile, position, readLen);
                        position += chunk.length;
                        for (String line : extractLines(chunk, parser)) {
                            handleLine(line, parser, ctx, true);
                        }
                    }
                }
                long now = System.currentTimeMillis();
                long probeInterval = ctx.loggedIn ? PROBE_INTERVAL_LOGGED_IN_MS : PROBE_INTERVAL_MS;
                if (onebot != null && now - lastProbeAt >= probeInterval) {
                    lastProbeAt = now;
                    LoginProbe probe = probe(onebot);
                    if (probe.loggedIn() && !ctx.loggedIn) {
                        ctx.loggedIn = true;
                        if (probe.userId() != null) {
                            ctx.accountQq = String.valueOf(probe.userId());
                        }
                        snapshotLoggedIn(ctx);
                        printLoggedIn(ctx);
                    } else if (!probe.loggedIn() && ctx.loggedIn) {
                        ctx.loggedIn = false;
                        snapshot = new LoginSnapshot(false, ctx.accountQq, ctx.webuiUrl,
                                null, null, 0L, false, false);
                        printLine("[QQ 登录] 检测到登录态失效，等待重新扫码（LLBot 输出新的二维码后会自动打印到这里）…");
                    }
                }
                Thread.sleep(POLL_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                log.debug("[自动启动] 登录控制台监视异常，稍后重试: {}", e.getMessage());
            }
        }
    }

    /**
     * 处理单行日志（live=true 时遇到事件会打印提示；扫描历史尾部时只更新 parser 状态不打印）
     */
    private void handleLine(String rawLine, PromptParser parser, ConsoleContext ctx, boolean live) {
        String plain = stripAnsi(rawLine).trim();
        Matcher uin = UIN_PATTERN.matcher(plain);
        if (uin.find()) {
            ctx.accountQq = uin.group(1);
        }
        Event event = parser.acceptLine(rawLine);
        if (!live) {
            return;
        }
        if (parser.webuiUrl != null && !parser.webuiUrl.isBlank()) {
            ctx.webuiUrl = parser.webuiUrl;
        }
        switch (event) {
            case PROMPT -> {
                snapshotPrompt(ctx, parser.lastPrompt);
                printQrPrompt(ctx, parser.lastPrompt);
            }
            case EXPIRED -> {
                snapshotExpired(ctx, false);
                printLine("[QQ 登录] 上一张二维码已过期，LLBot 将自动刷新下一张（约 2 分钟），新码生成后会自动打印…");
            }
            case STOP -> {
                snapshotExpired(ctx, true);
                printManualRefreshPrompt(ctx);
            }
            case WEBUI -> ensureWaitingSnapshot(ctx);
            case NONE -> {
            }
        }
    }

    /**
     * 后端重启时 LLBot 已在运行：从日志尾部恢复当前扫码状态；返回读取起点（文件尾）
     */
    private long inspectExisting(Path logFile, ConsoleContext ctx, PromptParser parser) {
        long size = 0L;
        try {
            if (!Files.exists(logFile)) {
                return 0L;
            }
            size = Files.size(logFile);
            if (ctx.loggedIn) {
                return size;
            }
            int readLen = (int) Math.min(size, TAIL_READ_LIMIT);
            long start = size - readLen;
            byte[] tail = readBytes(logFile, start, readLen);
            if (start > 0) {
                int idx = indexOf(tail, (byte) '\n');
                if (idx >= 0 && idx + 1 < tail.length) {
                    byte[] trimmed = new byte[tail.length - idx - 1];
                    System.arraycopy(tail, idx + 1, trimmed, 0, trimmed.length);
                    tail = trimmed;
                }
            }
            for (String line : extractLines(tail, parser)) {
                handleLine(line, parser, ctx, false);
            }
            if (parser.webuiUrl != null && !parser.webuiUrl.isBlank()) {
                ctx.webuiUrl = parser.webuiUrl;
            }
            if (parser.stopped) {
                snapshotExpired(ctx, true);
                printManualRefreshPrompt(ctx);
            } else if (parser.lastPrompt != null && !parser.expired) {
                snapshotPrompt(ctx, parser.lastPrompt);
                printQrPrompt(ctx, parser.lastPrompt);
            } else if (parser.lastPrompt != null || parser.expired) {
                snapshotExpired(ctx, false);
                printWaitingPrompt(ctx);
            } else if (!ctx.loggedIn) {
                ensureWaitingSnapshot(ctx);
            }
        } catch (Exception e) {
            log.debug("[自动启动] 恢复 LLBot 登录提示失败: {}", e.getMessage());
        }
        return Math.max(size, 0L);
    }

    private void snapshotLoggedIn(ConsoleContext ctx) {
        snapshot = new LoginSnapshot(true, ctx.accountQq, ctx.webuiUrl, null, null, 0L, false, false);
    }

    private void snapshotPrompt(ConsoleContext ctx, PromptData prompt) {
        snapshot = new LoginSnapshot(false, ctx.accountQq, ctx.webuiUrl,
                prompt == null ? null : prompt.pngPath,
                prompt == null ? null : prompt.qrUrl,
                System.currentTimeMillis(), false, false);
    }

    private void snapshotExpired(ConsoleContext ctx, boolean stopped) {
        LoginSnapshot prev = snapshot;
        snapshot = new LoginSnapshot(false, ctx.accountQq, ctx.webuiUrl,
                prev == null ? null : prev.pngPath,
                prev == null ? null : prev.qrUrl,
                prev == null ? 0L : prev.qrAt(),
                true, stopped || (prev != null && prev.stopped()));
    }

    private void ensureWaitingSnapshot(ConsoleContext ctx) {
        LoginSnapshot prev = snapshot;
        if (prev != null && !prev.loggedIn()) {
            snapshot = new LoginSnapshot(false, ctx.accountQq, ctx.webuiUrl,
                    prev.pngPath(), prev.qrUrl(), prev.qrAt(), prev.expired(), prev.stopped());
        } else if (prev == null) {
            snapshot = new LoginSnapshot(false, ctx.accountQq, ctx.webuiUrl,
                    null, null, 0L, false, false);
        }
    }

    private LoginProbe probe(OneBotProperties onebot) {
        URI apiBase = URI.create(onebot.apiBaseUrl());
        HttpRequest request = HttpRequest.newBuilder(apiBase.resolve("/get_login_info"))
                .timeout(Duration.ofMillis(PROBE_TIMEOUT_MS))
                .header("Authorization", "Bearer " + onebot.apiToken())
                .GET()
                .build();
        try {
            HttpResponse<String> resp = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                return new LoginProbe(false, null);
            }
            JSONObject body = JSONUtil.parseObj(resp.body());
            if (body.getInt("retcode", -1) != 0) {
                return new LoginProbe(false, null);
            }
            JSONObject data = body.getJSONObject("data");
            Long userId = data == null ? null : data.getLong("user_id");
            return new LoginProbe(true, userId);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new LoginProbe(false, null);
        } catch (Exception e) {
            return new LoginProbe(false, null);
        }
    }

    private String accountFromArgs() {
        List<String> args = props.bot().args();
        if (args == null) {
            return null;
        }
        for (String arg : args) {
            if (arg != null && arg.startsWith("--ntqq-account=")) {
                String value = arg.substring("--ntqq-account=".length()).trim();
                if (!value.isEmpty() && !"0".equals(value)) {
                    return value;
                }
            }
        }
        return null;
    }

    private static void printQrPrompt(ConsoleContext ctx, PromptData prompt) {
        if (prompt == null || prompt.block == null || prompt.block.isEmpty()) {
            return;
        }
        String account = ctx.accountQq != null && !ctx.accountQq.isBlank() ? "（QQ " + ctx.accountQq + "）" : "";
        StringBuilder header = new StringBuilder();
        header.append('\n');
        header.append("============================================================\n");
        header.append("[QQ 登录] 机器人").append(account).append(" 尚未登录，需要扫码\n");
        header.append("  WebUI 登录页 : ").append(ctx.webuiUrl).append('\n');
        if (prompt.pngPath != null && !prompt.pngPath.isBlank()) {
            header.append("  二维码图片   : ").append(prompt.pngPath).append('\n');
        }
        if (prompt.qrUrl != null && !prompt.qrUrl.isBlank()) {
            header.append("  二维码网址   : ").append(prompt.qrUrl).append('\n');
        }
        header.append("  以上任一地址都能扫码；也可直接扫下方终端二维码（约 2 分钟有效，过期自动刷新重打）\n");
        header.append("------------------------------------------------------------\n");
        System.out.println(header);
        for (String line : prompt.block) {
            System.out.println(line);
        }
        System.out.println("============================================================\n");
        System.out.flush();
    }

    private static void printManualRefreshPrompt(ConsoleContext ctx) {
        System.out.println("""

                ============================================================
                [QQ 登录] 二维码连续过期，LLBot 已停止自动刷新，需要手动刷新二维码：
                  打开 WebUI 登录页 : %s
                  在登录页点击刷新二维码后，用手机 QQ 扫码登录
                ============================================================

                """.formatted(ctx.webuiUrl));
        System.out.flush();
    }

    private static void printWaitingPrompt(ConsoleContext ctx) {
        System.out.println("""

                ============================================================
                [QQ 登录] 上一张二维码已过期，LLBot 正在等待扫码
                  请打开 WebUI 登录页查看/刷新二维码 : %s
                  若 LLBot 已停止自动刷新，在登录页点刷新后可继续扫码
                ============================================================

                """.formatted(ctx.webuiUrl));
        System.out.flush();
    }

    private static void printLoggedIn(ConsoleContext ctx) {
        String account = ctx.accountQq != null && !ctx.accountQq.isBlank() ? "（QQ " + ctx.accountQq + "）" : "";
        System.out.println("""

                ============================================================
                [QQ 登录] 登录成功%s，协议端已就绪，群消息/决策会实时流入管理端。
                ============================================================

                """.formatted(account));
        System.out.flush();
    }

    private static void printLine(String text) {
        System.out.println(text);
        System.out.flush();
    }

    private static byte[] readBytes(Path file, long offset, int length) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            raf.seek(offset);
            byte[] buf = new byte[length];
            int filled = 0;
            while (filled < length) {
                int n = raf.read(buf, filled, length - filled);
                if (n < 0) {
                    break;
                }
                filled += n;
            }
            if (filled == length) {
                return buf;
            }
            byte[] actual = new byte[filled];
            System.arraycopy(buf, 0, actual, 0, filled);
            return actual;
        }
    }

    private static List<String> extractLines(byte[] chunk, PromptParser parser) {
        parser.pendingLine.write(chunk, 0, chunk.length);
        byte[] all = parser.pendingLine.toByteArray();
        List<String> lines = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < all.length; i++) {
            if (all[i] == '\n') {
                int end = i;
                if (end > start && all[end - 1] == '\r') {
                    end--;
                }
                lines.add(new String(all, start, end - start, StandardCharsets.UTF_8));
                start = i + 1;
            }
        }
        parser.pendingLine.reset();
        if (start < all.length) {
            parser.pendingLine.write(all, start, all.length - start);
        }
        return lines;
    }

    private static int indexOf(byte[] data, byte target) {
        for (int i = 0; i < data.length; i++) {
            if (data[i] == target) {
                return i;
            }
        }
        return -1;
    }

    private static String stripAnsi(String text) {
        return text == null ? "" : ANSI.matcher(text).replaceAll("");
    }

    private static String afterColon(String plain, String marker) {
        int idx = plain.indexOf(marker);
        if (idx < 0) {
            return null;
        }
        String value = plain.substring(idx + marker.length()).trim();
        return value.isEmpty() ? null : value;
    }

    private record LoginProbe(boolean loggedIn, Long userId) {
    }

    private enum Event {
        NONE, WEBUI, PROMPT, EXPIRED, STOP
    }

    private static final class ConsoleContext {
        private String webuiUrl = DEFAULT_WEBUI_URL;
        private String accountQq;
        private boolean loggedIn;
    }

    private static final class PromptData {
        private final List<String> block;
        private final String pngPath;
        private final String qrUrl;

        private PromptData(List<String> block, String pngPath, String qrUrl) {
            this.block = block;
            this.pngPath = pngPath;
            this.qrUrl = qrUrl;
        }
    }

    /**
     * LLBot 登录日志状态机：QR 块（头部 + ANSI 行 + 等号线）→ 二维码图片路径 → 二维码网址。
     * 记录最近一次完整提示、是否过期/停止自动刷新，供电台本地流式打印与重启尾部恢复共用。
     */
    private static final class PromptParser {
        private final ByteArrayOutputStream pendingLine = new ByteArrayOutputStream();
        private final List<String> block = new ArrayList<>();
        private boolean inBlock;
        private boolean collectingLinks;
        private String pngPath;
        private String qrUrl;
        private int postLines;

        private PromptData lastPrompt;
        private boolean stopped;
        private boolean expired;
        private String webuiUrl;

        private void resetStream() {
            pendingLine.reset();
            resetBlock();
            lastPrompt = null;
            stopped = false;
            expired = false;
        }

        private void resetBlock() {
            block.clear();
            inBlock = false;
            collectingLinks = false;
            pngPath = null;
            qrUrl = null;
            postLines = 0;
        }

        private Event acceptLine(String rawLine) {
            String plain = stripAnsi(rawLine).trim();
            if (inBlock) {
                block.add(rawLine);
                if (plain.matches("={10,}")) {
                    inBlock = false;
                    collectingLinks = true;
                    postLines = 0;
                }
                return Event.NONE;
            }
            if (collectingLinks) {
                return acceptLinkOrControl(rawLine, plain);
            }
            return acceptIdle(plain);
        }

        private Event acceptIdle(String plain) {
            if (plain.isEmpty()) {
                return Event.NONE;
            }
            if (plain.contains(WEBUI_URL_MARK)) {
                String url = plain.substring(plain.indexOf(WEBUI_URL_MARK) + WEBUI_URL_MARK.length()).trim();
                if (!url.isEmpty()) {
                    webuiUrl = url;
                    return Event.WEBUI;
                }
            }
            Matcher started = WEBUI_STARTED.matcher(plain);
            if (started.find()) {
                if (webuiUrl == null || webuiUrl.isBlank()) {
                    webuiUrl = "http://" + started.group(1) + "/";
                    return Event.WEBUI;
                }
            }
            if (plain.contains(QR_STOP_MARK) || (plain.contains("已自动刷新") && plain.contains(QR_STOP_ALT_MARK))) {
                stopped = true;
                expired = true;
                resetBlock();
                return Event.STOP;
            }
            if (plain.contains(QR_HEADER_MARK)) {
                resetBlock();
                lastPrompt = null;
                stopped = false;
                expired = false;
                inBlock = true;
                block.add(plain);
                return Event.NONE;
            }
            if (plain.contains(QR_EXPIRED_MARK)) {
                boolean firstExpire = !expired;
                expired = true;
                return firstExpire ? Event.EXPIRED : Event.NONE;
            }
            return Event.NONE;
        }

        private Event acceptLinkOrControl(String rawLine, String plain) {
            if (plain.contains(QR_STOP_MARK) || (plain.contains("已自动刷新") && plain.contains(QR_STOP_ALT_MARK))) {
                stopped = true;
                expired = true;
                resetBlock();
                return Event.STOP;
            }
            if (plain.contains(QR_EXPIRED_MARK)) {
                expired = true;
                resetBlock();
                return Event.EXPIRED;
            }
            if (plain.contains(QR_HEADER_MARK)) {
                resetBlock();
                lastPrompt = null;
                stopped = false;
                expired = false;
                inBlock = true;
                block.add(rawLine);
                return Event.NONE;
            }
            if (plain.contains(QR_PNG_MARK)) {
                pngPath = afterColon(plain, QR_PNG_MARK);
                postLines = 0;
                return Event.NONE;
            }
            if (plain.contains(QR_URL_MARK)) {
                qrUrl = afterColon(plain, QR_URL_MARK);
                lastPrompt = new PromptData(List.copyOf(block), pngPath, qrUrl);
                stopped = false;
                expired = false;
                resetBlock();
                return Event.PROMPT;
            }
            if (!plain.isEmpty()) {
                postLines++;
            }
            if (postLines > 8) {
                resetBlock();
            }
            return Event.NONE;
        }

    }
}
