package com.annosoft.server.dashboard.client;

import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;

/**
 * 下游服务的 HTTP Interface 声明式客户端（SB 6.0+ / SB4 正统用法）。
 * <p>
 * 只声明接口 + @GetExchange 注解，运行时由 HttpServiceProxyFactory 生成代理实现，
 * 替代 RestTemplate/手写 HTTP 调用——用法与 Feign 类似但零额外依赖。
 */
public interface DownstreamClient {

    @GetExchange("/api/mock/weather")
    String weather(@RequestParam String city, @RequestParam long delayMs);

    @GetExchange("/api/mock/news")
    String news(@RequestParam long delayMs);

    @GetExchange("/api/mock/rate")
    String rate(@RequestParam long delayMs);
}
