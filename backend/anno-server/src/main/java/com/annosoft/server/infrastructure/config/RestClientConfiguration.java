package com.annosoft.server.infrastructure.config;

import com.annosoft.server.dashboard.client.DownstreamClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
// Framework 7 变化：RestClientAdapter 从 org.springframework.web.service.invoker 移到了 web.client.support
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

/**
 * RestClient / HTTP Interface 配置（infrastructure 层：外部调用属于技术设施）。
 * <p>
 * RestClient.Builder 由 Spring Boot 自动装配，可被 yml/拦截器定制。
 * 这里自调用 localhost:8080 模拟下游——每个请求在独立线程上处理，
 * 即使全局开启虚拟线程也不会自锁（不会有"线程占着连接等自己"的死锁）。
 */
@Configuration
public class RestClientConfiguration {

    @Bean
    public DownstreamClient downstreamClient(RestClient.Builder builder) {
        RestClient restClient = builder.baseUrl("http://localhost:8080").build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build()
                .createClient(DownstreamClient.class);
    }
}
