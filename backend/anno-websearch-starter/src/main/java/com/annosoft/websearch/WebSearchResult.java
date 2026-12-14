package com.annosoft.websearch;

/**
 * 单条搜索结果：标题、链接、摘要（均为纯文本）。
 * publishedDate 为发布日期原文（RSS 主路径返回 Bing pubDate 原文，HTML 兜底路径为空串），
 * 不做时区换算/格式化——日期解析依赖 Bing 本地化输出格式，直接透传给模型自行判读更稳
 */
public record WebSearchResult(String title, String url, String snippet, String publishedDate) {
}
