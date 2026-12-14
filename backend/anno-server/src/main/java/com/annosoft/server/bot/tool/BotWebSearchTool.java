package com.annosoft.server.bot.tool;

import com.annosoft.websearch.WebSearchClient;
import com.annosoft.websearch.WebSearchResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * 群聊 AI 的联网搜索工具：把 {@link WebSearchClient} 的结果格式化成模型可读文本。
 * 通过 Spring AI function calling 注册（decide() 里 .tools() 挂载），模型遇到实时问题
 * 自主决定调用，框架内部自动执行并把结果回喂模型再组织回复。
 * 模块开关 anno.websearch.enabled=false 时本 Bean 不存在，AI 链路无工具、行为与从前一致
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "anno.websearch", name = "enabled", havingValue = "true")
public class BotWebSearchTool {

    private final WebSearchClient searchClient;

    /**
     * 每次调用时的当前时间行（含年份）：群友问「S赛 决赛 时间」这类不带年份的问题时，
     * 模型得先知道「现在是哪年」才能把 query 锚定本届（2026-11 → S16）；实测上下文时间行
     * 没有年份时推不出来，裸 query 会搜回混合往届的结果。多轮工具循环里每轮重取，始终最新
     */
    private static final DateTimeFormatter NOW_CN = DateTimeFormatter.ofPattern("yyyy年M月d日 E HH:mm", Locale.CHINA);

    public BotWebSearchTool(WebSearchClient searchClient) {
        this.searchClient = searchClient;
    }

    /**
     * 工具入口：返回编号列表文本（当前时间/日期/摘要/来源）；无结果返回提示语让模型自然降级
     * （用已有知识答或坦白不知道），不抛异常——异常会被外层 decide 兜底成整轮回复失败，太重。
     * 描述里明确「关键词式查询 + 可换词重搜」：实测 Bing 对自然语言问句会退化成无关结果
     * （「今天有什么大新闻」→ 黄历网站；「上海天气」→ 天气站），关键词式查询才准；
     * 赛事/时事类实测不带届次会搜到往年内容（「S赛 冠军」→ 历届冠军列表），带届次一次搜准
     */
    @Tool(description = "联网搜索实时信息（天气、新闻、价格、赛事比分等）。"
            + "query 用 2~6 个关键词（如「上海 天气」「金价 走势」），不要用完整问句；"
            + "赛事、新闻类尽量带上届次/赛季等限定词（如「S16 半决赛」而不是「英雄联盟 决赛」）；"
            + "若问题没写明年份/届次，先按当前时间推算并补进关键词再查"
            + "（如 2026 年 11 月的「S赛 决赛 时间」应查「S16 决赛 时间」）；"
            + "若结果过旧或与问题无关，换个更具体/无歧义的说法再搜一次"
            + "（复合词可能被拆开误判，改用缩写或别名，如 LOL 代替英雄联盟）。"
            + "非实时问题不要调用")
    public String webSearch(String query) {
        String now = "【当前时间】" + NOW_CN.format(LocalDateTime.now());
        List<WebSearchResult> results = searchClient.search(query);
        if (results.isEmpty()) {
            log.info("[webSearch] query={}\n  结果:（没有搜索到相关结果）", query);
            return now + "\n（没有搜索到相关结果）";
        }
        StringBuilder sb = new StringBuilder(now).append('\n');
        for (int i = 0; i < results.size(); i++) {
            WebSearchResult r = results.get(i);
            sb.append(i + 1).append(". ").append(r.title()).append('\n');
            if (notBlank(r.publishedDate())) {
                sb.append("   日期: ").append(r.publishedDate()).append('\n');
            }
            if (notBlank(r.snippet())) {
                sb.append("   ").append(r.snippet()).append('\n');
            }
            if (notBlank(r.url())) {
                sb.append("   来源: ").append(r.url()).append('\n');
            }
        }
        String feed = sb.toString().trim();
        log.info("[webSearch] query={}\n{}", query, feed);
        return feed;
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
