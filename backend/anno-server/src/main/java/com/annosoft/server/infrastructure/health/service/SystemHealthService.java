package com.annosoft.server.infrastructure.health.service;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.annosoft.onebot.config.OneBotProperties;
import com.annosoft.rag.config.AnnoRagProperties;
import com.annosoft.server.bot.autostart.config.BotAutoStartProperties;
import com.annosoft.server.bot.autostart.service.BotLoginConsoleNotifier;
import com.annosoft.server.bot.sing.config.BotSingProperties;
import com.annosoft.server.bot.sing.config.BotSingSettings;
import com.annosoft.server.bot.voice.config.BotVoiceProperties;
import com.annosoft.server.bot.voice.config.BotVoiceSettings;
import com.annosoft.server.infrastructure.health.vo.SystemHealthVO;
import com.annosoft.server.infrastructure.health.vo.SystemHealthVO.AutostartInfo;
import com.annosoft.server.infrastructure.health.vo.SystemHealthVO.BotLoginStatus;
import com.annosoft.server.infrastructure.health.vo.SystemHealthVO.ServiceStatus;
import com.annosoft.server.knowledge.persistence.KnowledgeDocEntity;
import com.annosoft.server.knowledge.persistence.KnowledgeDocMapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.lang.management.ManagementFactory;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * 系统健康体检（只读）：并行探测关键依赖 + 协议端登录态，供系统健康页展示。
 * 所有远程探测都带短超时并强制 HTTP/1.1（本机明文 h2c 升级会被部分链路吞掉）；
 * 单个组件失败只标记该组件 down/degraded，不影响其它探测与页面加载。
 */
@Slf4j
@Service
public class SystemHealthService {

    private static final long PROBE_TIMEOUT_MS = 1500;
    private static final String DEFAULT_WEBUI_URL = "http://127.0.0.1:3080/";
    private static final int MAX_QR_IMAGE_BYTES = 2 * 1024 * 1024;

    private final ObjectProvider<DataSource> dataSourceProvider;
    private final ObjectProvider<StringRedisTemplate> redisProvider;
    private final ObjectProvider<OneBotProperties> onebotPropsProvider;
    private final ObjectProvider<BotVoiceSettings> voiceSettingsProvider;
    private final ObjectProvider<BotSingSettings> singSettingsProvider;
    private final BotLoginConsoleNotifier loginNotifier;
    private final ObjectProvider<AnnoRagProperties> ragPropsProvider;
    private final ObjectProvider<KnowledgeDocMapper> knowledgeDocMapperProvider;
    private final BotAutoStartProperties autoStartProperties;
    private final Environment environment;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(PROBE_TIMEOUT_MS))
            .version(HttpClient.Version.HTTP_1_1)
            .build();

    public SystemHealthService(ObjectProvider<DataSource> dataSourceProvider,
                               ObjectProvider<StringRedisTemplate> redisProvider,
                               ObjectProvider<OneBotProperties> onebotPropsProvider,
                               ObjectProvider<BotVoiceSettings> voiceSettingsProvider,
                               ObjectProvider<BotSingSettings> singSettingsProvider,
                               BotLoginConsoleNotifier loginNotifier,
                               ObjectProvider<AnnoRagProperties> ragPropsProvider,
                               ObjectProvider<KnowledgeDocMapper> knowledgeDocMapperProvider,
                               BotAutoStartProperties autoStartProperties,
                               Environment environment) {
        this.dataSourceProvider = dataSourceProvider;
        this.redisProvider = redisProvider;
        this.onebotPropsProvider = onebotPropsProvider;
        this.voiceSettingsProvider = voiceSettingsProvider;
        this.singSettingsProvider = singSettingsProvider;
        this.loginNotifier = loginNotifier;
        this.ragPropsProvider = ragPropsProvider;
        this.knowledgeDocMapperProvider = knowledgeDocMapperProvider;
        this.autoStartProperties = autoStartProperties;
        this.environment = environment;
    }

    public SystemHealthVO overview() {
        long now = System.currentTimeMillis();
        ServiceStatus backend = new ServiceStatus("backend", "AnnoSoft 后端", "up", "运行中", 0L,
                "管理端 API 与机器人事件入口运行正常", "/health", true);

        ServiceStatus mysql = probeMysql();
        ServiceStatus redis = probeRedis();
        OneBotProbe onebotProbe = probeOneBot();
        ServiceStatus onebot = buildOnebotService(onebotProbe);
        ServiceStatus gptsovits = probeGptSoVits();
        ServiceStatus sing = probeSing();
        ServiceStatus rag = probeRag();

        List<ServiceStatus> services = new ArrayList<>();
        services.add(backend);
        services.add(mysql);
        services.add(redis);
        services.add(onebot);
        services.add(gptsovits);
        services.add(sing);
        services.add(rag);

        String overallStatus = "up";
        String overallLabel = "运行正常";
        boolean coreDown = "down".equals(mysql.status()) || "down".equals(redis.status());
        if (coreDown) {
            overallStatus = "down";
            overallLabel = "核心依赖异常";
        } else if ((onebotProbe.enabled && (!onebotProbe.reachable || !onebotProbe.loggedIn))
                || "down".equals(gptsovits.status())
                || "degraded".equals(rag.status())) {
            overallStatus = "degraded";
            overallLabel = "需要关注";
        }

        BotLoginStatus botLogin = buildBotLogin(onebotProbe);
        AutostartInfo autostart = new AutostartInfo(
                autoStartProperties.enabled(),
                autoStartProperties.bot().enabled(),
                autoStartProperties.bot().command(),
                autoStartProperties.bot().logName(),
                "data/autostart/" + autoStartProperties.bot().logName() + ".log",
                autoStartProperties.gptsovits().enabled(),
                autoStartProperties.bot().readyTimeoutSeconds());

        return new SystemHealthVO(
                now,
                ManagementFactory.getRuntimeMXBean().getUptime() / 1000L,
                overallStatus,
                overallLabel,
                services,
                botLogin,
                autostart);
    }

    private ServiceStatus probeMysql() {
        DataSource dataSource = dataSourceProvider.getIfAvailable();
        String endpoint = environment.getProperty("spring.datasource.url", "");
        if (dataSource == null) {
            return new ServiceStatus("mysql", "MySQL", "disabled", "未启用", 0L,
                    "anno.mybatis.enabled=false 或未配置数据源", endpoint, true);
        }
        long started = System.currentTimeMillis();
        try (Connection connection = dataSource.getConnection()) {
            boolean valid = connection.isValid(2);
            long latency = System.currentTimeMillis() - started;
            if (valid) {
                return new ServiceStatus("mysql", "MySQL", "up", "运行中", latency,
                        "数据库连接正常，bot 消息落库可用", endpoint, true);
            }
            return new ServiceStatus("mysql", "MySQL", "down", "异常", latency,
                    "连接校验失败", endpoint, true);
        } catch (Exception e) {
            return new ServiceStatus("mysql", "MySQL", "down", "不可用",
                    System.currentTimeMillis() - started, "连接失败：" + brief(e), endpoint, true);
        }
    }

    private ServiceStatus probeRedis() {
        StringRedisTemplate redis = redisProvider.getIfAvailable();
        String endpoint = environment.getProperty("spring.data.redis.host", "localhost")
                + ":" + environment.getProperty("spring.data.redis.port", "6379");
        if (redis == null) {
            return new ServiceStatus("redis", "Redis", "disabled", "未启用", 0L,
                    "anno.redis.enabled=false", endpoint, true);
        }
        long started = System.currentTimeMillis();
        try {
            String pong = redis.execute((RedisCallback<String>) RedisConnection::ping);
            long latency = System.currentTimeMillis() - started;
            if ("PONG".equalsIgnoreCase(pong)) {
                return new ServiceStatus("redis", "Redis", "up", "运行中", latency,
                        "PING 正常，限流 / 会话 / 决策追踪可用", endpoint, true);
            }
            return new ServiceStatus("redis", "Redis", "down", "异常", latency,
                    "PING 返回异常：" + pong, endpoint, true);
        } catch (Exception e) {
            return new ServiceStatus("redis", "Redis", "down", "不可用",
                    System.currentTimeMillis() - started, "连接失败：" + brief(e), endpoint, true);
        }
    }

    private OneBotProbe probeOneBot() {
        OneBotProperties props = onebotPropsProvider.getIfAvailable();
        if (props == null) {
            return new OneBotProbe(false, false, false, null, null, 0L, null, "OneBot 模块未启用");
        }
        long started = System.currentTimeMillis();
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(props.apiBaseUrl()).resolve("/get_login_info"))
                    .timeout(Duration.ofMillis(PROBE_TIMEOUT_MS))
                    .version(HttpClient.Version.HTTP_1_1)
                    .header("Authorization", "Bearer " + props.apiToken())
                    .GET()
                    .build();
            HttpResponse<String> resp = http.send(request, HttpResponse.BodyHandlers.ofString());
            long latency = System.currentTimeMillis() - started;
            if (resp.statusCode() != 200) {
                return new OneBotProbe(true, true, false, null, null, latency, props,
                        "OneBot API 返回 HTTP " + resp.statusCode());
            }
            JSONObject body = JSONUtil.parseObj(resp.body());
            if (body.getInt("retcode", -1) != 0) {
                return new OneBotProbe(true, true, false, null, null, latency, props,
                        "协议端在线，但 QQ 尚未登录（等待扫码）");
            }
            JSONObject data = body.getJSONObject("data");
            Long userId = data == null ? null : data.getLong("user_id");
            String nickname = data == null ? null : data.getStr("nickname");
            return new OneBotProbe(true, true, true, userId, nickname, latency, props, null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new OneBotProbe(true, false, false, null, null, System.currentTimeMillis() - started,
                    props, "探测被中断");
        } catch (Exception e) {
            return new OneBotProbe(true, false, false, null, null, System.currentTimeMillis() - started,
                    props, "无法连接 OneBot API：" + brief(e));
        }
    }

    private ServiceStatus buildOnebotService(OneBotProbe probe) {
        if (!probe.enabled) {
            return new ServiceStatus("onebot", "OneBot / LLBot", "disabled", "未启用", 0L,
                    "anno.onebot.enabled=false", null, true);
        }
        String endpoint = probe.props.apiBaseUrl();
        if (probe.loggedIn) {
            String who = probe.userId == null ? "" : "QQ " + probe.userId
                    + (probe.nickname == null || probe.nickname.isBlank() ? "" : "（" + probe.nickname + "）");
            return new ServiceStatus("onebot", "OneBot / LLBot", "up", "已登录", probe.latencyMs,
                    "协议端在线，已登录 " + who, endpoint, true);
        }
        if (probe.reachable) {
            return new ServiceStatus("onebot", "OneBot / LLBot", "degraded", "等待登录", probe.latencyMs,
                    "协议端在线，但 QQ 尚未登录，需要扫码", endpoint, true);
        }
        return new ServiceStatus("onebot", "OneBot / LLBot", "down", "不可用", probe.latencyMs,
                probe.detail, endpoint, true);
    }

    private ServiceStatus probeGptSoVits() {
        BotVoiceSettings settings = voiceSettingsProvider.getIfAvailable();
        BotVoiceProperties props = settings == null ? null : settings.current();
        if (props == null || !props.enabled()) {
            return new ServiceStatus("gptsovits", "GPT-SoVITS 语音", "disabled", "已关闭", 0L,
                    "anno.voice.enabled=false，语音功能未开启", null, false);
        }
        long started = System.currentTimeMillis();
        try {
            URI docs = URI.create(props.baseUrl()).resolve("/docs");
            HttpRequest request = HttpRequest.newBuilder(docs)
                    .timeout(Duration.ofMillis(PROBE_TIMEOUT_MS))
                    .version(HttpClient.Version.HTTP_1_1)
                    .GET()
                    .build();
            HttpResponse<Void> resp = http.send(request, HttpResponse.BodyHandlers.discarding());
            long latency = System.currentTimeMillis() - started;
            if (resp.statusCode() == 200) {
                return new ServiceStatus("gptsovits", "GPT-SoVITS 语音", "up", "运行中", latency,
                        "TTS 服务在线（角色 " + props.character() + "）",
                        props.baseUrl(), false);
            }
            return new ServiceStatus("gptsovits", "GPT-SoVITS 语音", "down", "异常", latency,
                    "健康检查返回 HTTP " + resp.statusCode() + "（日语语音将降级文字）",
                    props.baseUrl(), false);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ServiceStatus("gptsovits", "GPT-SoVITS 语音", "down", "异常",
                    System.currentTimeMillis() - started, "探测被中断", props.baseUrl(), false);
        } catch (Exception e) {
            return new ServiceStatus("gptsovits", "GPT-SoVITS 语音", "down", "未就绪",
                    System.currentTimeMillis() - started,
                    "GPT-SoVITS 未启动（日语语音降级文字）：" + brief(e), props.baseUrl(), false);
        }
    }

    private ServiceStatus probeSing() {
        BotSingSettings settings = singSettingsProvider.getIfAvailable();
        BotSingProperties props = settings == null ? null : settings.current();
        if (props == null || !props.enabled() || props.baseUrl() == null || props.baseUrl().isBlank()) {
            return new ServiceStatus("sing", "点唱歌声服务", "disabled", "未配置", 0L,
                    "anno.sing.base-url 未配置（台式机歌声服务未接入，点唱不启用）",
                    props == null ? null : props.baseUrl(), false);
        }
        String baseUrl = props.baseUrl().strip().replaceAll("/+$", "");
        long started = System.currentTimeMillis();
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/health"))
                    .timeout(Duration.ofMillis(PROBE_TIMEOUT_MS))
                    .version(HttpClient.Version.HTTP_1_1)
                    .GET()
                    .build();
            HttpResponse<String> resp = http.send(request, HttpResponse.BodyHandlers.ofString());
            long latency = System.currentTimeMillis() - started;
            if (resp.statusCode() != 200) {
                return new ServiceStatus("sing", "点唱歌声服务", "down", "异常", latency,
                        "健康检查返回 HTTP " + resp.statusCode() + "（点唱降级音乐卡片）", props.baseUrl(), false);
            }
            JSONObject obj = JSONUtil.parseObj(resp.body());
            boolean busy = Boolean.TRUE.equals(obj.getBool("busy"));
            Integer freeVram = obj.getInt("free_vram_mb");
            String gpu = obj.getStr("gpu", "");
            String detail = (busy ? "正在唱（任务进行中）" : "在线 · 空闲")
                    + (freeVram == null ? "" : "，空闲显存 " + freeVram + "MB")
                    + (gpu == null || gpu.isBlank() ? "" : "（" + gpu + "）");
            return new ServiceStatus("sing", "点唱歌声服务", "up", "运行中", latency, detail, props.baseUrl(), false);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ServiceStatus("sing", "点唱歌声服务", "down", "异常",
                    System.currentTimeMillis() - started, "探测被中断", props.baseUrl(), false);
        } catch (Exception e) {
            return new ServiceStatus("sing", "点唱歌声服务", "down", "未就绪",
                    System.currentTimeMillis() - started,
                    "台式机歌声服务不可达（未开机/服务未起，点唱降级音乐卡片）：" + brief(e),
                    props.baseUrl(), false);
        }
    }

    private ServiceStatus probeRag() {
        AnnoRagProperties rag = ragPropsProvider.getIfAvailable();
        String endpoint = rag == null ? "" : rag.storePath();
        if (rag == null || !rag.enabled()) {
            return new ServiceStatus("rag", "RAG 向量库", "disabled", "已关闭", 0L,
                    "anno.rag.enabled=false", endpoint, false);
        }
        boolean storeReady = rag.storePath() != null && !rag.storePath().isBlank()
                && Files.isRegularFile(Path.of(rag.storePath()));
        String embeddingModel = environment.getProperty("spring.ai.openai.embedding.options.model", "");
        long[] stats = loadKnowledgeStats();
        if (!storeReady) {
            return new ServiceStatus("rag", "RAG 向量库", "degraded", "待建库", 0L,
                    "向量索引尚未生成（上传文档后自动建库）", endpoint, false);
        }
        return new ServiceStatus("rag", "RAG 向量库", "up", "就绪", 0L,
                "向量库就绪 · " + stats[0] + " 篇文档 / " + stats[1] + " 切片 · embedding "
                        + (embeddingModel.isBlank() ? "未配置" : embeddingModel),
                endpoint, false);
    }

    private long[] loadKnowledgeStats() {
        KnowledgeDocMapper mapper = knowledgeDocMapperProvider.getIfAvailable();
        if (mapper == null) {
            return new long[]{0L, 0L};
        }
        try {
            List<KnowledgeDocEntity> docs = mapper.selectList(
                    new QueryWrapper<KnowledgeDocEntity>().select("chunk_count"));
            long chunks = 0L;
            for (KnowledgeDocEntity doc : docs) {
                if (doc != null && doc.getChunkCount() != null) {
                    chunks += doc.getChunkCount();
                }
            }
            return new long[]{docs.size(), chunks};
        } catch (Exception e) {
            return new long[]{0L, 0L};
        }
    }

    private BotLoginStatus buildBotLogin(OneBotProbe probe) {
        if (!probe.enabled) {
            return new BotLoginStatus(false, false, false, null, null, null, null, null, 0L,
                    "OneBot 模块未启用", false, null, null, null, false, false, 0L, null);
        }
        BotLoginConsoleNotifier.LoginSnapshot snap = loginNotifier.snapshot();
        String webuiUrl = snap != null && snap.webuiUrl() != null && !snap.webuiUrl().isBlank()
                ? snap.webuiUrl() : DEFAULT_WEBUI_URL;
        String logFile = "data/autostart/" + autoStartProperties.bot().logName() + ".log";
        String accountQq = probe.loggedIn && probe.userId != null
                ? String.valueOf(probe.userId)
                : snap != null && snap.accountQq() != null && !snap.accountQq().isBlank()
                ? snap.accountQq() : parseAccountFromArgs();

        if (probe.loggedIn) {
            String message = "已登录 QQ " + (probe.userId == null ? "" : probe.userId)
                    + (probe.nickname == null || probe.nickname.isBlank() ? "" : "（" + probe.nickname + "）")
                    + "，群消息与决策流可实时流入";
            return new BotLoginStatus(true, true, true, probe.userId, probe.nickname, accountQq,
                    probe.props.apiBaseUrl(), webuiUrl, probe.latencyMs, message,
                    false, null, null, null, false, false, 0L, logFile);
        }

        boolean qrExpired = snap != null && snap.expired();
        boolean qrStopped = snap != null && snap.stopped();
        long qrUpdatedAt = snap == null ? 0L : snap.qrAt();
        String qrUrl = snap == null ? null : snap.qrUrl();
        String qrImageDataUrl = null;
        boolean qrAvailable = false;
        if (snap != null && !qrExpired && !qrStopped && snap.pngPath() != null && !snap.pngPath().isBlank()) {
            try {
                Path qrFile = Path.of(snap.pngPath());
                if (Files.isRegularFile(qrFile) && Files.size(qrFile) <= MAX_QR_IMAGE_BYTES) {
                    byte[] bytes = Files.readAllBytes(qrFile);
                    qrImageDataUrl = "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes);
                    qrAvailable = true;
                }
            } catch (Exception e) {
                log.debug("读取 LLBot 登录二维码失败: {}", e.getMessage());
            }
        }
        String qrExpiredMessage = null;
        if (qrStopped) {
            qrExpiredMessage = "二维码连续过期，LLBot 已停止自动刷新；请打开 LLBot WebUI 登录页点击刷新二维码后再扫码";
        } else if (qrExpired) {
            qrExpiredMessage = "上一张二维码已过期，LLBot 正在自动刷新下一张；也可打开 WebUI 登录页查看";
        }
        String message;
        if (!probe.reachable) {
            message = "协议端未启动或无法连接 OneBot API；检查自动拉起或手动启动 LLBot";
        } else if (qrAvailable) {
            message = "等待扫码登录（二维码约 2 分钟有效，过期自动刷新；也可打开 WebUI 登录页扫码）";
        } else if (qrExpiredMessage != null) {
            message = qrExpiredMessage;
        } else {
            message = "协议端在线，等待 QQ 扫码登录（请查看控制台二维码或打开 WebUI 登录页）";
        }
        return new BotLoginStatus(true, probe.reachable, false, null, null, accountQq,
                probe.props.apiBaseUrl(), webuiUrl, probe.latencyMs, message,
                qrAvailable, qrImageDataUrl, qrUrl, qrExpiredMessage, qrExpired, qrStopped,
                qrUpdatedAt, logFile);
    }

    private String parseAccountFromArgs() {
        List<String> args = autoStartProperties.bot().args();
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

    private static String brief(Exception e) {
        String message = e.getMessage();
        if (message == null || message.isBlank()) {
            return e.getClass().getSimpleName();
        }
        return message.length() <= 120 ? message : message.substring(0, 120) + "…";
    }

    private record OneBotProbe(boolean enabled, boolean reachable, boolean loggedIn, Long userId,
                               String nickname, long latencyMs, OneBotProperties props,
                               String detail) {
    }
}
