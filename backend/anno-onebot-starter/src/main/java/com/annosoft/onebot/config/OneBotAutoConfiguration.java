package com.annosoft.onebot.config;

import com.annosoft.onebot.client.OneBotClient;
import com.annosoft.onebot.handler.OneBotHandler;
import com.annosoft.onebot.web.OneBotEventController;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import java.util.concurrent.ExecutorService;

/**
 * OneBot 自动配置，开关：anno.onebot.enabled（默认关闭——不启用 QQ 机器人时零开销）。
 * 事件 handler 由业务方提供（ObjectProvider：一个都没有时事件接收仍工作，只是分发给空列表）。
 */
@Slf4j
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "anno.onebot", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(OneBotProperties.class)
public class OneBotAutoConfiguration {

    @Bean
    public OneBotClient oneBotClient(OneBotProperties properties) {
        return new OneBotClient(properties);
    }

    @Bean
    public OneBotEventController oneBotEventController(OneBotProperties properties,
                                                       ObjectProvider<OneBotHandler> handlerProvider,
                                                       ExecutorService oneBotEventExecutor) {
        log.info("anno-onebot 已启用: 事件上报路径 POST /onebot/event, OneBot HTTP API={}", properties.apiBaseUrl());
        return new OneBotEventController(properties, handlerProvider, oneBotEventExecutor);
    }

    /**
     * 事件分发专用虚拟线程执行器（与 DashboardAppService 的命名方式一致：Thread.Builder 工厂）。
     * 销毁方法由 {@link OneBotEventExecutor#close()} 自定义：限时等待在途事件，
     * 避免 JDK ExecutorService#close() 的无限等待阻塞 JVM 关停。
     */
    @Bean
    public ExecutorService oneBotEventExecutor() {
        return new OneBotEventExecutor();
    }
}
