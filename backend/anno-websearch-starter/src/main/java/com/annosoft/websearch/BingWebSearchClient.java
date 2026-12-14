package com.annosoft.websearch;

import com.annosoft.websearch.config.AnnoWebSearchProperties;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.io.StringReader;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Bing 搜索实现：HTTP GET + 解析，不驱真浏览器。
 * <p>
 * 主路径走 RSS 结构化输出（format=rss）：与结果页解析同源（organic 列表逐条一致，2026-11-13 实测
 * 「S16 半决赛 BLG T1」两边前 5 条完全相同），但摘要完整不截断、自带发布日期、schema 稳定——
 * HTML 结果页 selector（li.b_algo 等）是 Bing 改版即失效的脆点，退居兜底。
 * 浏览器端多出来的「AI 概览」是 JS 渲染，HTTP 拿不到，不在本实现范围内。
 * <p>
 * 脆弱点：Bing 页面结构改版会让兜底 selector 失效（表现为搜到 0 条），所有失败统一降级为
 * 空列表不外抛——搜索是 AI 回复的锦上添花，不能因为它阻断回复主链路。
 */
@Slf4j
public class BingWebSearchClient implements WebSearchClient {

    private static final String SEARCH_URL = "https://cn.bing.com/search";

    /** 预热入口：首次搜索前访问一次首页拿 cookie（Bing 对无 cookie 请求降级 SERP，见 warmUp 注释） */
    private static final String HOME_URL = "https://cn.bing.com/";

    /** 真浏览器 UA：默认 Java UA 拿到的页面缺结果结构，还容易被判机器人弹验证 */
    private static final String USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    /** 结果页摘要候选 selector：Bing 改过多次类名，从主用到兜底依次尝试（仅 HTML 兜底路径使用） */
    private static final List<String> SNIPPET_SELECTORS = List.of(".b_caption p", ".b_algoSlug", "p");

    private static final int SNIPPET_MAX_CHARS = 200;

    /** 首次请求搜到 0 条后的重试间隔：Bing 偶发返回缺结果结构的变体页，隔 1 秒再试即恢复 */
    private static final long RETRY_DELAY_MILLIS = 1_000;

    private final HttpClient http;
    private final AnnoWebSearchProperties props;

    /** 预热只做一次；volatile 双检锁，搜索并发低，竞争时多打一次首页也无害 */
    private volatile boolean warmedUp;

    public BingWebSearchClient(AnnoWebSearchProperties props) {
        this.props = props;
        this.http = HttpClient.newBuilder()
                // 关键：带 cookie 会话。实测（2026-11-13）无 cookie 时 Bing 返回降级版结果页——
                // 简单查询看不出差别，难查询（缩写/黑话如「S赛」）的 organic 会整体退化为无关结果；
                // 预热拿 cookie 后同一查询的 organic 即包含正确答案
                .cookieHandler(new CookieManager())
                .connectTimeout(Duration.ofMillis(Math.min(props.timeoutMillis(), 3_000)))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    @Override
    public List<WebSearchResult> search(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        try {
            warmUp();
            List<WebSearchResult> results = fetchRss(query);
            if (results.isEmpty()) {
                Thread.sleep(RETRY_DELAY_MILLIS);
                results = fetchRss(query);
            }
            if (results.isEmpty()) {
                results = fetchAndParseHtml(query);
            }
            log.info("Bing 搜索完成: query={}, 命中={} 条", query, results.size());
            return results;
        } catch (Exception e) {
            log.warn("Bing 搜索失败，降级为无结果: query={}", query, e);
            return List.of();
        }
    }

    /** 首次搜索前访问一次首页建立 cookie 会话；失败不阻断（退回无 cookie 搜索，简单查询仍可用） */
    private void warmUp() {
        if (warmedUp) {
            return;
        }
        synchronized (this) {
            if (warmedUp) {
                return;
            }
            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create(HOME_URL))
                        .timeout(Duration.ofMillis(props.timeoutMillis()))
                        .header("User-Agent", USER_AGENT)
                        .GET()
                        .build();
                http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            } catch (Exception e) {
                log.warn("Bing 首页预热失败，退回无 cookie 搜索: {}", e.getMessage());
            }
            warmedUp = true;
        }
    }

    /** RSS 主路径：单次请求+XML 解析；非 200（可能被风控）视为无结果，让上层走兜底 */
    private List<WebSearchResult> fetchRss(String query) throws IOException, InterruptedException {
        String url = SEARCH_URL
                + "?q=" + URLEncoder.encode(query.trim(), StandardCharsets.UTF_8)
                + "&mkt=zh-CN&setlang=zh-CN&count=" + props.maxResults() + "&format=rss";
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMillis(props.timeoutMillis()))
                .header("User-Agent", USER_AGENT)
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .GET()
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
            log.warn("Bing RSS 返回非 200（可能被风控）: query={}, status={}", query, response.statusCode());
            return List.of();
        }
        return parseRss(response.body());
    }

    /**
     * 解析 RSS item：title/link/description/pubDate（实体由 XML 解析器还原）。
     * 内容来自外部 HTTP 响应，禁用 DTD 防 XXE。pubDate 原文透传（Bing 中文站输出如
     * 「周四, 12 11月 2026 21:51:00 GMT」，本地化格式不稳定，格式化交给模型判读）
     */
    private List<WebSearchResult> parseRss(String xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            org.w3c.dom.Document doc = factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
            org.w3c.dom.NodeList items = doc.getElementsByTagName("item");
            List<WebSearchResult> results = new ArrayList<>();
            for (int i = 0; i < items.getLength() && results.size() < props.maxResults(); i++) {
                org.w3c.dom.Element item = (org.w3c.dom.Element) items.item(i);
                String title = childText(item, "title");
                String url = childText(item, "link");
                if (title.isEmpty() || url.isEmpty()) {
                    continue;
                }
                results.add(new WebSearchResult(title, url, clip(childText(item, "description")),
                        childText(item, "pubDate")));
            }
            return results;
        } catch (Exception e) {
            log.warn("Bing RSS 解析失败，退回结果页解析: {}", e.getMessage());
            return List.of();
        }
    }

    private static String childText(org.w3c.dom.Element item, String tag) {
        org.w3c.dom.NodeList nodes = item.getElementsByTagName(tag);
        return nodes.getLength() == 0 ? "" : nodes.item(0).getTextContent().trim();
    }

    /** HTML 兜底路径：RSS 不可用时（改版/风控）退回结果页解析，保证功能不整体失效 */
    private List<WebSearchResult> fetchAndParseHtml(String query) throws IOException, InterruptedException {
        String url = SEARCH_URL
                + "?q=" + URLEncoder.encode(query.trim(), StandardCharsets.UTF_8)
                + "&mkt=zh-CN&setlang=zh-CN&count=" + props.maxResults();
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMillis(props.timeoutMillis()))
                .header("User-Agent", USER_AGENT)
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .GET()
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
            log.warn("Bing 搜索返回非 200（可能被风控）: query={}, status={}", query, response.statusCode());
            return List.of();
        }
        return parseHtml(response.body());
    }

    /** 解析 li.b_algo 结果条目：h2 a 是标题+链接，摘要按候选 selector 兜底 */
    private List<WebSearchResult> parseHtml(String html) {
        Document doc = Jsoup.parse(html);
        List<WebSearchResult> results = new ArrayList<>();
        for (Element item : doc.select("li.b_algo")) {
            Element link = item.selectFirst("h2 a");
            if (link == null) {
                continue;
            }
            String title = link.text().trim();
            String url = link.attr("href").trim();
            if (title.isEmpty() || url.isEmpty()) {
                continue;
            }
            results.add(new WebSearchResult(title, url, snippet(item), ""));
            if (results.size() >= props.maxResults()) {
                break;
            }
        }
        return results;
    }

    /** 结果页摘要：候选 selector 依次尝试取纯文本（Jsoup .text() 已还原 HTML 实体） */
    private String snippet(Element item) {
        for (String selector : SNIPPET_SELECTORS) {
            Element el = item.selectFirst(selector);
            if (el != null && !el.text().isBlank()) {
                return clip(el.text().trim());
            }
        }
        return "";
    }

    /** 纯文本摘要超长截断省 token */
    private static String clip(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String trimmed = text.trim();
        return trimmed.length() <= SNIPPET_MAX_CHARS ? trimmed : trimmed.substring(0, SNIPPET_MAX_CHARS) + "...";
    }
}
