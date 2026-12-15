package com.annosoft.server.infrastructure.devtools.service;

import com.annosoft.server.infrastructure.devtools.config.FrontendDevProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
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
 * 前端 dev server 自动拉起（纯开发期便利，anno.frontend.autostart.enabled 默认关）：
 * 后端完全就绪（ApplicationReadyEvent）后虚拟线程异步拉起 npm run dev，不阻塞启动。
 * <ul>
 *   <li>幂等：dev 端口已活直接跳过，后端反复重启不叠加 vite 进程；</li>
 *   <li>部署守卫：frontend 目录不存在（jar 部署场景）warn 跳过，不影响后端；</li>
 *   <li>孤儿化：与 BotAutoStarter 同款 sh -c '"$@" &' 包装——子进程被 launchd 收养，
 *       IDE 停止杀整树时前端不连带退出；日志追加写 data/autostart/frontend.log；</li>
 *   <li>PATH 补偿：npm 是 {@code #!/usr/bin/env node} 脚本，IDEA 从 Dock 启动的受限 PATH
 *       找不到 node——把 command 所在目录前置进子进程 PATH（vite/esbuild 同样受益）。</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "anno.frontend.autostart", name = "enabled", havingValue = "true")
public class FrontendDevStarter {

    private static final Path LOG_DIR = Path.of("data/autostart");
    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration PROBE_INTERVAL = Duration.ofSeconds(1);

    private final FrontendDevProperties props;
    // HTTP/1.1 强制：默认 HTTP/2 对明文 http 发 h2c Upgrade 请求，vite/本机代理链路不应答致超时
    // （HTTP/1.1 与裸 socket 实测均 200）；NO_PROXY 排除系统代理干扰回环探测
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(PROBE_TIMEOUT)
            .version(HttpClient.Version.HTTP_1_1)
            .proxy(HttpClient.Builder.NO_PROXY)
            .build();

    public FrontendDevStarter(FrontendDevProperties props) {
        this.props = props;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        Thread.ofVirtual().name("frontend-dev-").start(this::launch);
    }

    private void launch() {
        // vite 默认 host=localhost，Node 17+ 可能只绑 IPv6 回环——双栈都探，漏探会重复拉起。
        // 用 HTTP 200 而非 TCP 连通判活：本机存在瞬时 accept 连接的幽灵监听（TCP 探活假阳性），
        // 只 accept 不应答 HTTP 的进程不算 dev server
        URI index4 = URI.create("http://127.0.0.1:" + props.port() + "/");
        URI index6 = URI.create("http://[::1]:" + props.port() + "/");
        if (httpOk(index4) || httpOk(index6)) {
            log.info("[前端自动启动] dev server 已在运行（端口 {}），跳过启动", props.port());
            return;
        }
        Path workDir = Path.of(props.workingDir());
        if (!Files.isDirectory(workDir)) {
            log.warn("[前端自动启动] 跳过：前端工程目录不存在（jar 部署场景属正常）：{}", workDir.toAbsolutePath());
            return;
        }
        if (!Files.isExecutable(Path.of(props.command()))) {
            log.error("[前端自动启动] 跳过：npm 不存在或不可执行：{}", props.command());
            return;
        }
        long startedAt = System.nanoTime();
        log.info("[前端自动启动] 拉起 npm run dev（工作目录 {}，端口 {}）...", workDir, props.port());
        List<String> command = new ArrayList<>();
        command.add(props.command());
        command.addAll(props.args());
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(workDir.toFile());
        // npm 的 env node shebang 与 vite 子进程都依赖 PATH，command 所在目录前置补入
        String binDir = Path.of(props.command()).toAbsolutePath().getParent().toString();
        pb.environment().merge("PATH", binDir, (old, add) -> add + ":" + old);
        try {
            startDetachedWithLogFile(pb, "frontend");
        } catch (IOException e) {
            log.error("[前端自动启动] 拉起失败：{}", e.getMessage(), e);
            return;
        }
        long deadline = System.nanoTime() + Duration.ofSeconds(props.readyTimeoutSeconds()).toNanos();
        while (System.nanoTime() < deadline) {
            if (httpOk(index4) || httpOk(index6)) {
                log.info("[前端自动启动] dev server 已就绪（耗时 {}s）: http://127.0.0.1:{}",
                        elapsedSeconds(startedAt), props.port());
                return;
            }
            sleepQuietly();
        }
        log.warn("[前端自动启动] 等待就绪超时（{}s）：查看启动日志 {}/frontend.log 排查",
                props.readyTimeoutSeconds(), LOG_DIR);
    }

    /**
     * 孤儿化拉起（与 BotAutoStarter 同模式）：sh 启动子进程后立即退出，子进程被 launchd
     * 收养（PPID=1）脱离后端进程树；stdout/stderr 持续追加写日志文件
     */
    private void startDetachedWithLogFile(ProcessBuilder target, String name) throws IOException {
        Path logFile = LOG_DIR.resolve(name + ".log");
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
}