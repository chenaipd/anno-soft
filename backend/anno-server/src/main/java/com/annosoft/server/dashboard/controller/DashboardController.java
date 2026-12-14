package com.annosoft.server.dashboard.controller;

import com.annosoft.common.result.R;
import com.annosoft.server.dashboard.service.DashboardAppService;
import com.annosoft.server.dashboard.vo.DashboardVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 看板聚合演示接口：对比传统线程池与虚拟线程的并发聚合
 * <p>
 * 用法：
 * <pre>
 * GET /api/dashboard/aggregate?mode=pool&threads=3&tasks=2   # 9 个任务挤 3 个线程，串行排队，约 1.2s+
 * GET /api/dashboard/aggregate?mode=virtual&tasks=2          # 9 个虚拟线程全并发，约 0.5s
 * </pre>
 * 观察 workerThreads 字段：pool 模式 3 个线程名反复出现；virtual 模式每个任务一个独立线程名。
 */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final DashboardAppService dashboardAppService;

    public DashboardController(DashboardAppService dashboardAppService) {
        this.dashboardAppService = dashboardAppService;
    }

    @GetMapping("/aggregate")
    public R<DashboardVO> aggregate(@RequestParam(defaultValue = "pool") String mode,
                                    @RequestParam(defaultValue = "3") int threads,
                                    @RequestParam(defaultValue = "2") int tasks) {
        return R.ok(dashboardAppService.aggregate(mode, threads, tasks));
    }
}
