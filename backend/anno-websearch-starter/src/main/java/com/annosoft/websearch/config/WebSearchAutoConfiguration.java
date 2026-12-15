package com.annosoft.websearch.config;

import com.annosoft.websearch.BingWebSearchClient;
import com.annosoft.websearch.DeepSeekWebSearchClient;
import com.annosoft.websearch.WebSearchClient;
import org.jsoup.Jsoup;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Web 搜索自动配置：按 anno.websearch.provider 装配 {@link WebSearchClient}。
 * deepseek（默认）= 自研搜索 API（结构化 JSON、国内直连、结果稳定）；bing = 结果页解析（免费兜底）。
 * 引入本模块后需显式开启：anno.websearch.enabled=true。
 * AI 侧通过工具注解消费（见 anno-server 的 BotWebSearchTool），本模块不依赖 Spring AI
 */
@AutoConfiguration
@ConditionalOnClass(Jsoup.class)
@ConditionalOnProperty(prefix = "anno.websearch", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(AnnoWebSearchProperties.class)
public class WebSearchAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(WebSearchClient.class)
    @ConditionalOnProperty(prefix = "anno.websearch", name = "provider", havingValue = "deepseek", matchIfMissing = true)
    public WebSearchClient deepSeekWebSearchClient(AnnoWebSearchProperties props) {
        return new DeepSeekWebSearchClient(props);
    }

    @Bean
    @ConditionalOnMissingBean(WebSearchClient.class)
    @ConditionalOnProperty(prefix = "anno.websearch", name = "provider", havingValue = "bing")
    public WebSearchClient bingWebSearchClient(AnnoWebSearchProperties props) {
        return new BingWebSearchClient(props);
    }
}
