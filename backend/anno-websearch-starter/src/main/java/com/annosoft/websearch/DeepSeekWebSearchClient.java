package com.annosoft.websearch;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.annosoft.websearch.config.AnnoWebSearchProperties;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * DeepSeek 自研搜索 API 实现：POST /v1/tools/search，与聊天复用同一个 DeepSeek API Key。
 * <p>
 * 取代 Bing 刮取成为主路径的原因（2026-12-16 实测）：Bing 按客户端信任度分级供结果——浏览器的
 * 长期 cookie + 真实 TLS 指纹 + JS 执行拿真实索引，裸 HTTP（一次性预热 cookie）对难查询一律拿
 * 降级/投毒 SERP（同查询浏览器有答案、客户端回无关垃圾，且间歇性投毒）。DeepSeek 搜索是结构化
 * JSON API，国内直连无需代理，结果稳定带长摘要（summary，600~800 字，专为模型阅读设计），
 * 支持 after:/before: 日期运算符，按成功请求计费（5 元/千次，空结果/失败不计费）。
 * <p>
 * 失败统一降级空列表不外抛（接口契约）：搜索是 AI 回复的锦上添花，不能阻断回复主链路。
 * 瞬时错误（429/5xx/超时/连接失败）按官方建议重试一次；4xx（key 无效/欠费）不重试。
 */
@Slf4j
public class DeepSeekWebSearchClient implements WebSearchClient {

    private static final String SEARCH_PATH = "/v1/tools/search";

    /**
     * 长摘要截断上限：DeepSeek summary 通常 600~800 字，留足答案空间又控 token
     */
    private static final int SUMMARY_MAX_CHARS = 800;

    /**
     * 正文截断上限（needContent=true 时）：正文可能整篇文章，截断防 token 爆炸
     */
    private static final int CONTENT_MAX_CHARS = 1500;

    private static final long RETRY_DELAY_MILLIS = 1_000;

    private final HttpClient http;
    private final AnnoWebSearchProperties props;

    public DeepSeekWebSearchClient(AnnoWebSearchProperties props) {
        this.props = props;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.min(props.timeoutMillis(), 3_000)))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    @Override
    public List<WebSearchResult> search(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        if (props.apiKey() == null || props.apiKey().isBlank()) {
            log.warn("DeepSeek 搜索未配置 api-key（anno.websearch.api-key / 环境变量 AI_API_KEY），降级为无结果");
            return List.of();
        }
        try {
            List<WebSearchResult> results;
            try {
                results = fetch(query);
            } catch (Exception transientError) {
                log.warn("DeepSeek 搜索瞬时失败，{}ms 后重试一次: query={}, {}",
                        RETRY_DELAY_MILLIS, query, transientError.getMessage());
                Thread.sleep(RETRY_DELAY_MILLIS);
                results = fetch(query);
            }
            log.info("DeepSeek 搜索完成: query={}, 命中={} 条", query, results.size());
            return results;
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("DeepSeek 搜索失败，降级为无结果: query={}", query, e);
            return List.of();
        }
    }

    /**
     * 单次请求：200 解析结果；429/5xx 抛 IOException 触发上层重试；其余非 200 视为无结果不重试
     */
    private List<WebSearchResult> fetch(String query) throws IOException, InterruptedException {
        String url = trimTrailingSlash(props.baseUrl()) + SEARCH_PATH;
        String body = JSONUtil.createObj()
                .set("query", query.trim())
                .set("count", props.maxResults())
                .set("need_content", props.needContent())
                .toString();
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMillis(props.timeoutMillis()))
                .header("Authorization", "Bearer " + props.apiKey())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        int status = response.statusCode();
        if (status == 429 || status >= 500) {
            throw new IOException("DeepSeek 搜索瞬时错误 status=" + status);
        }
        if (status != 200) {
            log.warn("DeepSeek 搜索返回非 200: query={}, status={}, body={}", query, status, abbreviate(response.body()));
            return List.of();
        }
        return parse(response.body());
    }

    /**
     * 解析 results 数组：title/url 必有，summary→snippet（长摘要喂模型），date 原文透传（RFC3339）
     */
    private List<WebSearchResult> parse(String body) {
        JSONObject root = JSONUtil.parseObj(body);
        JSONArray results = root.getJSONArray("results");
        if (results == null) {
            return List.of();
        }
        List<WebSearchResult> list = new ArrayList<>();
        for (int i = 0; i < results.size() && list.size() < props.maxResults(); i++) {
            JSONObject item = results.getJSONObject(i);
            String title = item.getStr("title", "");
            String url = item.getStr("url", "");
            if (title.isBlank() || url.isBlank()) {
                continue;
            }
            list.add(new WebSearchResult(title.trim(), url.trim(), snippetOf(item), item.getStr("date", "")));
        }
        return list;
    }

    /**
     * 喂模型的文本：needContent 且正文非空时优先正文（截断），否则长摘要 summary，再退短摘要 snippet
     */
    private String snippetOf(JSONObject item) {
        if (props.needContent()) {
            String content = item.getStr("content", "");
            if (!content.isBlank()) {
                return clip(content, CONTENT_MAX_CHARS);
            }
        }
        String summary = item.getStr("summary", "");
        String text = summary.isBlank() ? item.getStr("snippet", "") : summary;
        return clip(text, SUMMARY_MAX_CHARS);
    }

    private static String clip(String text, int maxChars) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String trimmed = text.trim();
        return trimmed.length() <= maxChars ? trimmed : trimmed.substring(0, maxChars) + "...";
    }

    private static String trimTrailingSlash(String base) {
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        String oneLine = text.replace('\n', ' ');
        return oneLine.length() <= 200 ? oneLine : oneLine.substring(0, 200) + "...";
    }
}