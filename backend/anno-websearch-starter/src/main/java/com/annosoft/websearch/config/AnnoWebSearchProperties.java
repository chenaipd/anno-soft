package com.annosoft.websearch.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Web 搜索模块配置项，前缀 anno.websearch（record 构造器绑定）
 *
 * @param enabled       模块总开关（默认关）：开启后群聊/私聊 AI 获得联网搜索工具能力
 * @param provider      搜索提供方：deepseek（默认，自研搜索 API，5 元/千次成功请求，国内直连、
 *                       结果稳定带长摘要）/ bing（结果页解析，零成本无 key，但 Bing 按客户端信任度
 *                       分级供结果，裸 HTTP 对难查询会拿降级/投毒 SERP，仅作免费兜底）
 * @param maxResults    单次搜索返回的最大条数（作为参考素材喂给模型，太多烧 token）
 * @param timeoutMillis HTTP 请求超时（毫秒）；超时降级为空结果，不阻断 AI 回复
 * @param baseUrl       DeepSeek 搜索端点基址（拼 /v1/tools/search）；provider=bing 时不用
 * @param apiKey        DeepSeek API Key（与聊天复用同一个 AI_API_KEY）；provider=bing 时不用
 * @param needContent   是否索取网页正文（content）：默认 false 用长摘要（summary）喂模型省 token；
 *                       true 时正文优先（适合答案藏在正文深处的查询，token 开销更大）
 */
@ConfigurationProperties(prefix = "anno.websearch")
public record AnnoWebSearchProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("deepseek") String provider,
        @DefaultValue("8") int maxResults,
        @DefaultValue("5000") int timeoutMillis,
        @DefaultValue("https://api.deepseek.com") String baseUrl,
        @DefaultValue("") String apiKey,
        @DefaultValue("false") boolean needContent) {
}
