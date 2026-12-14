package com.annosoft.server.dashboard.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 模拟慢下游服务：三个接口各自 sleep 指定毫秒后返回 JSON 字符串，
 * 供 /api/dashboard/aggregate 聚合演示使用（对比传统线程池 vs 虚拟线程）。
 * <p>
 * 用文本块（Java 15+）书写 JSON 模板，比转义引号的字符串拼接可读得多。
 * 阻塞用 Thread.sleep——虚拟线程的拿手好戏正是让廉价地阻塞大量线程成为可能。
 */
@RestController
@RequestMapping("/api/mock")
public class MockDownstreamController {

    @GetMapping("/weather")
    public String weather(@RequestParam String city, @RequestParam(defaultValue = "300") long delayMs)
            throws InterruptedException {
        Thread.sleep(delayMs);
        return """
                {"city": "%s", "temperatureC": %d}
                """.formatted(city, city.length() * 3 + 10);
    }

    @GetMapping("/news")
    public String news(@RequestParam(defaultValue = "500") long delayMs) throws InterruptedException {
        Thread.sleep(delayMs);
        return """
                {"headlines": ["头条一", "头条二", "头条三"]}
                """;
    }

    @GetMapping("/rate")
    public String rate(@RequestParam(defaultValue = "400") long delayMs) throws InterruptedException {
        Thread.sleep(delayMs);
        return """
                {"usdCny": "7.12"}
                """;
    }
}
