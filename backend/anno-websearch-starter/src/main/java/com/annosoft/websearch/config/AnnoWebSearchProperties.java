package com.annosoft.websearch.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Web 搜索模块配置项，前缀 anno.websearch（record 构造器绑定）
 *
 * @param enabled       模块总开关（默认关）：开启后群聊 AI 获得联网搜索工具能力
 * @param maxResults    单次搜索返回的最大条数（作为参考素材喂给模型，太多烧 token）。取 8 而非 5：
 *                       实测（2026-11-13「S16 半决赛 BLG T1」）Bing organic 第 8-9 位才是当天新闻
 *                       （即浏览器端顶部新闻卡同源），5 条会把新鲜结果整段截掉
 * @param timeoutMillis HTTP 请求超时（毫秒）；超时降级为空结果，不阻断 AI 回复
 */
@ConfigurationProperties(prefix = "anno.websearch")
public record AnnoWebSearchProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("8") int maxResults,
        @DefaultValue("5000") int timeoutMillis) {
}
