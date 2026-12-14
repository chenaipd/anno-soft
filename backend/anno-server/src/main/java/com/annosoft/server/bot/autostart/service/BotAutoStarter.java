package com.annosoft.server.bot.autostart.service;

import cn.hutool.json.JSONException;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.annosoft.onebot.config.OneBotProperties;
import com.annosoft.server.bot.autostart.config.BotAutoStartProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 后端就绪后自动拉起本机外部应用：NapCat（QQ 机器人协议端）与 GPT-SoVITS（日语 TTS api_v2）。
 * 设计要点：
 * <ul>
 *   <li><b>幂等先探测</b>：端口已通或进程仍在（pgrep 兜底，覆盖「模型加载中尚未监听端口」与
 *       多后端实例互踩的竞态窗口）则跳过拉起——后端反复重启不会叠加进程，GPT-SoVITS 模型
 *       加载实测 20~40s，存活时直接复用避免重等</li>
 *   <li><b>子进程孤儿化</b>（2026-11-16 拍板保留运行）：经 sh 后台化（{@code "$@" &}）拉起，
 *       sh 启动后立即退出、子进程被 launchd 收养（PPID=1）——IDE 的停止按钮按进程树整树终止时
 *       不会再被连带杀掉（2026-11-18 实证 IDEA 停止会杀掉直接 spawn 的子进程，导致每次重启后端
 *       都重等模型加载）；手动 pkill 管理</li>
 *   <li><b>不阻塞后端</b>：ApplicationReadyEvent 起两条虚拟线程并行拉起，就绪等待只轮询不抛错，
 *       超时仅告警——NapCat 未就绪期间消息上报不补投（先起后端再发消息的老口径不变），TTS 未就绪
 *       期间日文回复按既有降级路径退文字</li>
 *   <li><b>进程输出落盘</b>：stdout/stderr 合并追加到 data/autostart/{name}.log 排障
 *       （NapCat 的扫码提示/插件加载日志、api_v2 的 Uvicorn 就绪行都在这里）</li>
 * </ul>
 */
@Component
public class BotAutoStarter {

    private static final Logger log = LoggerFactory.getLogger(BotAutoStarter.class);
    private static final Duration PROBE_INTERVAL = Duration.ofSeconds(2);
    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(3);
    private static final String LOG_DIR = "data/autostart";

    private final BotAutoStartProperties props;
    private final ObjectProvider<OneBotProperties> onebotProps;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(PROBE_TIMEOUT).build();

    public BotAutoStarter(BotAutoStartProperties props,
                          ObjectProvider<OneBotProperties> onebotProps) {
        this.props = props;
        this.onebotProps = onebotProps;
        props.validate();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (!props.enabled()) {
            return;
        }
        Thread.ofVirtual().name("autostart-napcat").start(this::launchNapCat);
        Thread.ofVirtual().name("autostart-gptsovits").start(this::launchGptSoVits);
    }

    private void launchNapCat() {
        BotAutoStartProperties.NapCat cfg = props.napcat();
        if (!cfg.enabled()) {
            return;
        }
        OneBotProperties onebot = onebotProps.getIfAvailable();
        if (onebot == null) {
            log.warn("[自动启动] NapCat 跳过：OneBot 模块未启用（anno.onebot.enabled=false），缺少探测地址与 token");
            return;
        }
        URI apiBase = URI.create(onebot.apiBaseUrl());
        if (tcpOpen(apiBase.getHost(), portOf(apiBase))
                || processExists("MacOS/QQ.*-q " + cfg.qqNumber())) {
            log.info("[自动启动] NapCat 已在运行（{}），跳过启动", apiBase);
            return;
        }
        if (!Files.isExecutable(Path.of(cfg.command()))) {
            log.error("[自动启动] NapCat 跳过：QQ 可执行文件不存在或不可执行：{}", cfg.command());
            return;
        }
        long startedAt = System.nanoTime();
        log.info("[自动启动] NapCat 未在运行，以单进程注入模式拉起 QQ（qq={}）...", cfg.qqNumber());
        try {
            ProcessBuilder pb = new ProcessBuilder(
                    cfg.command(), "--no-sandbox", "-q", Long.toString(cfg.qqNumber()));
            // NapCat 原生插件（MoeHoo/napi2native/ffmpegAddon）只在 QQ 主进程能通过签名校验加载：
            // 单进程模式跳过 Utility worker 派发，核心直接跑在主进程（实测 2026-11-14 修复插件加载）
            pb.environment().put("NAPCAT_DISABLE_MULTI_PROCESS", "1");
            startDetachedWithLogFile(pb, "napcat");
        } catch (IOException e) {
            log.error("[自动启动] NapCat 拉起失败：{}", e.getMessage(), e);
            return;
        }
        awaitNapCatReady(apiBase, onebot.apiToken(), cfg.readyTimeoutSeconds(), startedAt);
    }

    private void awaitNapCatReady(URI apiBase, String apiToken, int timeoutSeconds, long startedAt) {
        long deadline = System.nanoTime() + Duration.ofSeconds(timeoutSeconds).toNanos();
        while (System.nanoTime() < deadline) {
            NapCatProbe probe = probeNapCat(apiBase, apiToken);
            if (probe == NapCatProbe.LOGGED_IN) {
                log.info("[自动启动] NapCat 已就绪且 bot 已登录（耗时 {}s）", elapsedSeconds(startedAt));
                return;
            }
            if (probe == NapCatProbe.UP_UNVERIFIED) {
                log.info("[自动启动] NapCat 服务端口已通但登录状态未确认（api-token 可能不一致），视为就绪");
                return;
            }
            sleepQuietly();
        }
        log.warn("[自动启动] 等待 NapCat 就绪超时（{}s）：QQ 若停在扫码/登录界面请手动登录 bot；"
                + "启动日志见 {}/napcat.log", timeoutSeconds, LOG_DIR);
    }

    private NapCatProbe probeNapCat(URI apiBase, String apiToken) {
        if (!tcpOpen(apiBase.getHost(), portOf(apiBase))) {
            return NapCatProbe.DOWN;
        }
        HttpRequest request = HttpRequest.newBuilder(apiBase.resolve("/get_login_info"))
                .timeout(PROBE_TIMEOUT)
                .header("Authorization", "Bearer " + apiToken)
                .GET()
                .build();
        try {
            HttpResponse<String> resp = http.send(request, HttpResponse.BodyHandlers.ofString());
            JSONObject body = JSONUtil.parseObj(resp.body());
            if (resp.statusCode() == 200 && body.getInt("retcode", -1) == 0) {
                return NapCatProbe.LOGGED_IN;
            }
            return NapCatProbe.UP_UNVERIFIED;
        } catch (JSONException e) {
            return NapCatProbe.UP_UNVERIFIED;
        } catch (IOException e) {
            return NapCatProbe.DOWN;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return NapCatProbe.DOWN;
        }
    }

    private void launchGptSoVits() {
        BotAutoStartProperties.GptSoVits cfg = props.gptsovits();
        if (!cfg.enabled()) {
            return;
        }
        URI docs = URI.create("http://" + cfg.host() + ":" + cfg.port()).resolve("/docs");
        if (httpOk(docs) || processExists("api_v2\\.py")) {
            log.info("[自动启动] GPT-SoVITS 已在运行（{}:{}），跳过启动", cfg.host(), cfg.port());
            return;
        }
        if (!Files.isExecutable(Path.of(cfg.python()))) {
            log.error("[自动启动] GPT-SoVITS 跳过：python 解释器不存在或不可执行：{}", cfg.python());
            return;
        }
        long startedAt = System.nanoTime();
        log.info("[自动启动] GPT-SoVITS 未在运行，拉起 api_v2（MPS 模型加载约 20~40s）...");
        try {
            ProcessBuilder pb = new ProcessBuilder(cfg.python(), "api_v2.py",
                    "-a", cfg.host(), "-p", Integer.toString(cfg.port()), "-c", cfg.config());
            pb.directory(Path.of(cfg.baseDir()).toFile());
            startDetachedWithLogFile(pb, "gptsovits");
        } catch (IOException e) {
            log.error("[自动启动] GPT-SoVITS 拉起失败：{}", e.getMessage(), e);
            return;
        }
        long deadline = System.nanoTime() + Duration.ofSeconds(cfg.readyTimeoutSeconds()).toNanos();
        while (System.nanoTime() < deadline) {
            if (httpOk(docs)) {
                log.info("[自动启动] GPT-SoVITS 已就绪（耗时 {}s）", elapsedSeconds(startedAt));
                return;
            }
            sleepQuietly();
        }
        log.warn("[自动启动] 等待 GPT-SoVITS 就绪超时（{}s）：查看启动日志 {}/gptsovits.log 排查",
                cfg.readyTimeoutSeconds(), LOG_DIR);
    }

    /**
     * 孤儿化拉起：命令包进 {@code sh -c '"$@" &'} 后台执行——sh 启动子进程后立即退出，子进程
     * 被 launchd 收养（PPID=1），脱离后端进程树，IDE 停止杀整树时不再被连带；stdout/stderr
     * 由子进程继承 sh 的重定向（持续追加写日志文件），环境变量与工作目录同样经 sh 继承
     */
    private void startDetachedWithLogFile(ProcessBuilder target, String name) throws IOException {
        Path logFile = Path.of(LOG_DIR, name + ".log");
        Files.createDirectories(logFile.getParent());
        List<String> wrap = new ArrayList<>();
        wrap.add("/bin/sh");
        wrap.add("-c");
        wrap.add("\"$@\" &");
        wrap.add("sh");
        wrap.addAll(target.command());
        ProcessBuilder sh = new ProcessBuilder(wrap);
        sh.environment().putAll(target.environment());
        if (target.directory() != null) {
            sh.directory(target.directory());
        }
        sh.redirectErrorStream(true);
        sh.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()));
        sh.start();
    }

    private boolean processExists(String pattern) {
        try {
            return new ProcessBuilder("pgrep", "-f", pattern).start().waitFor() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static int portOf(URI uri) {
        return uri.getPort() > 0 ? uri.getPort() : 80;
    }

    private boolean tcpOpen(String host, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), (int) PROBE_TIMEOUT.toMillis());
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private boolean httpOk(URI url) {
        HttpRequest request = HttpRequest.newBuilder(url).timeout(PROBE_TIMEOUT).GET().build();
        try {
            return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 200;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private void sleepQuietly() {
        try {
            Thread.sleep(PROBE_INTERVAL.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private long elapsedSeconds(long startedAt) {
        return Duration.ofNanos(System.nanoTime() - startedAt).toSeconds();
    }

    private enum NapCatProbe {
        DOWN, LOGGED_IN, UP_UNVERIFIED
    }
}
