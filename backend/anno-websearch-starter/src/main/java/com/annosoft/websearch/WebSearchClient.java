package com.annosoft.websearch;

import java.util.List;

/**
 * Web 搜索抽象接口：输入一个问题，返回结果列表。
 * 当前实现是 Bing 结果页解析（零 API 成本、无 key）；日后要换付费搜索 API 或真浏览器方案，
 * 换这个接口的实现即可，上层 AI 工具代码不动。
 */
public interface WebSearchClient {

    /**
     * 搜索并返回 top N 结果。
     * 失败/无结果返回空列表——调用方（AI 工具）按「没搜到」降级，本接口永不外抛异常
     */
    List<WebSearchResult> search(String query);
}
