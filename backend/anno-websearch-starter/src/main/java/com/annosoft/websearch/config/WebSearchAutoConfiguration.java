package com.annosoft.websearch.config;

import com.annosoft.websearch.BingWebSearchClient;
import com.annosoft.websearch.WebSearchClient;
import org.jsoup.Jsoup;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Web 搜索自动配置：提供 Bing 页面解析版 {@link WebSearchClient}。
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
    public WebSearchClient bingWebSearchClient(AnnoWebSearchProperties props) {
        return new BingWebSearchClient(props);
    }
}
