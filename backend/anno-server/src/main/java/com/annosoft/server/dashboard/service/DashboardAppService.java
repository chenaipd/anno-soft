package com.annosoft.server.dashboard.service;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.annosoft.server.dashboard.model.Panel;
import com.annosoft.server.dashboard.model.PanelFetchResult;
import com.annosoft.server.dashboard.service.DashboardSummarizer;
import com.annosoft.server.dashboard.client.DownstreamClient;
import com.annosoft.server.dashboard.vo.DashboardVO;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * 看板聚合应用服务：并发调用 3×N 个慢下游，对比传统线程池 vs 虚拟线程。
 * <p>
 * ThreadLocal 在虚拟线程下的三个注意点（本类是观察样本）：
 * <ol>
 *   <li>Tomcat 虚拟线程模式（spring.threads.virtual.enabled=true）下每个请求一个新虚拟线程、用完即弃，
 *       UserContext 这类请求级 ThreadLocal 的「忘清理」泄漏风险天然消失（afterCompletion 清理仍保留，好习惯）。</li>
 *   <li>本类 executor 提交的子任务是「应用自建」线程——不继承请求线程的 ThreadLocal
 *       （InheritableThreadLocal 对池化线程也不可靠）。开启 anno.auth.enabled 后可实验：
 *       子任务里 UserContext.getUserId() 为 null，而请求线程（serverThread 字段）里有值。
 *       跨边界传递上下文的正确演进方向是 ScopedValue（JDK 25 正式）。</li>
 *   <li>JDK 21 中虚拟线程在 synchronized 块内阻塞 IO 会 pin 住载体线程（JDK 24 JEP 491 已修复）；
 *       热路径阻塞推荐 ReentrantLock。本项目无此问题。</li>
 * </ol>
 */
@Service
public class DashboardAppService {

    private final DownstreamClient downstreamClient;

    public DashboardAppService(DownstreamClient downstreamClient) {
        this.downstreamClient = downstreamClient;
    }

    /**
     * @param mode          virtual=每任务一个虚拟线程；其他值=固定大小线程池（threads 个线程）
     * @param threads       线程池模式的线程数
     * @param tasksPerPanel 每种面板抓几次（总任务数 = 3 × tasksPerPanel）
     */
    public DashboardVO aggregate(String mode, int threads, int tasksPerPanel) {
        boolean virtual = "virtual".equalsIgnoreCase(mode);
        // 知识点：newVirtualThreadPerTaskExecutor() 创建的虚拟线程是无名的（getName() 为空串），
        // 要命名得用 Thread.ofVirtual().name(prefix, start).factory() + newThreadPerTaskExecutor——
        // 虚拟线程的创建从「工厂方法」细化为「Thread.Builder 工厂」，命名/打日志时可观测
        ExecutorService executor = virtual
                ? Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("vt-", 1).factory())
                : Executors.newFixedThreadPool(threads);        // 传统池：线程昂贵，必须复用
        String serverThread = Thread.currentThread().getName(); // 处理本次 HTTP 请求的线程（观察 Tomcat 切换效果）

        List<Callable<PanelFetchResult>> tasks = new ArrayList<>();
        for (int i = 1; i <= tasksPerPanel; i++) {
            final int n = i; // lambda 只能捕获 final/事实上 final 的变量
            tasks.add(() -> fetchWeather("city-" + n));
            tasks.add(this::fetchNews);
            tasks.add(this::fetchRate);
        }

        long start = System.currentTimeMillis();
        List<Future<PanelFetchResult>> futures;
        try (executor) { // ExecutorService 实现了 AutoCloseable（JDK 19+）：close() = shutdown + 等待任务结束
            futures = tasks.stream().map(executor::submit).toList();
        }
        long elapsed = System.currentTimeMillis() - start;

        List<PanelFetchResult> results = futures.stream().map(this::awaitQuietly).toList();
        List<DashboardVO.PanelOutcome> panels = results.stream().map(DashboardAppService::toOutcome).toList();
        // 虚拟线程模式：每个任务独立线程名，workerThreads 无重复；线程池模式：threads 个名字反复出现
        List<String> workerThreads = results.stream()
                .map(r -> r instanceof PanelFetchResult.Success s ? s.workerThread() : null)
                .distinct()
                .toList();
        return new DashboardVO(virtual ? "virtual" : "pool", elapsed, serverThread, panels, workerThreads);
    }

    // ---------- 三个下游抓取：失败转 Failure，不让单点失败炸掉整次聚合 ----------

    private PanelFetchResult fetchWeather(String city) {
        long start = System.currentTimeMillis();
        try {
            JSONObject json = JSONUtil.parseObj(downstreamClient.weather(city, 300));
            Panel panel = new Panel.Weather(json.getStr("city"), json.getInt("temperatureC", 0));
            return success(panel, start);
        } catch (Exception e) {
            return new PanelFetchResult.Failure("weather:" + city, e.getMessage());
        }
    }

    private PanelFetchResult fetchNews() {
        long start = System.currentTimeMillis();
        try {
            JSONObject json = JSONUtil.parseObj(downstreamClient.news(500));
            Panel panel = new Panel.News(json.getJSONArray("headlines").toList(String.class));
            return success(panel, start);
        } catch (Exception e) {
            return new PanelFetchResult.Failure("news", e.getMessage());
        }
    }

    private PanelFetchResult fetchRate() {
        long start = System.currentTimeMillis();
        try {
            JSONObject json = JSONUtil.parseObj(downstreamClient.rate(400));
            Panel panel = new Panel.Rate(json.getStr("usdCny"));
            return success(panel, start);
        } catch (Exception e) {
            return new PanelFetchResult.Failure("rate", e.getMessage());
        }
    }

    private PanelFetchResult success(Panel panel, long start) {
        return new PanelFetchResult.Success(panel, System.currentTimeMillis() - start, Thread.currentThread().getName());
    }

    private PanelFetchResult awaitQuietly(Future<PanelFetchResult> future) {
        try {
            return future.get();
        } catch (Exception e) {
            return new PanelFetchResult.Failure("unknown", e.getMessage());
        }
    }

    // ---------- sealed → DTO 映射：switch 模式匹配，穷尽检查由编译器保证 ----------

    private static DashboardVO.PanelOutcome toOutcome(PanelFetchResult result) {
        return switch (result) {
            case PanelFetchResult.Success s -> {
                String name = switch (s.panel()) { // 内层 switch 同样对 sealed 的 Panel 穷尽
                    case Panel.Weather w -> "weather:" + w.city();
                    case Panel.News ignored -> "news";        // ignored：解构出的字段不用时可命名 ignored
                    case Panel.Rate ignored -> "rate";
                };
                yield new DashboardVO.PanelOutcome(name, true, DashboardSummarizer.summarize(s),
                        s.costMillis(), s.workerThread());
            }
            case PanelFetchResult.Failure f -> new DashboardVO.PanelOutcome(f.panelName(), false, f.reason(), 0, null);
        };
    }
}
