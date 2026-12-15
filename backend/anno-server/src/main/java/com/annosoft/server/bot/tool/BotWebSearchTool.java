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
 * 群聊/私聊 AI 的联网搜索工具：把 {@link WebSearchClient} 的结果格式化成模型可读文本。
 * 通过 Spring AI function calling 注册（decide()/askAi() 里 .tools() 挂载），模型遇到实时问题
 * 自主决定调用，框架内部自动执行并把结果回喂模型再组织回复。
 * 模块开关 anno.websearch.enabled=false 时本 Bean 不存在，AI 链路无工具、行为与从前一致
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "anno.websearch", name = "enabled", havingValue = "true")
public class BotWebSearchTool {

    /**
     * 联网搜索能力硬声明（私聊/群聊系统提示词共用，单一出处）：拥有工具 + 追问优先复用已有资料 +
     * 禁止幻觉「自己没有搜索工具」。实测模型会幻觉没工具并被上下文自我强化（绝区零/科隆 major 明明
     * 可搜却张口说没有），软建议压不住，必须硬声明；追问复用资料避免答案在刚搜到的资料里却二次搜索
     */
    public static final String SEARCH_HINT = "\n\n【联网搜索】你拥有 webSearch 联网搜索工具，覆盖天气/新闻/价格/赛事/游戏版本等一切实时信息。"
            + "回答实时问题前先看【你最近查到的资料】，里面有答案就直接用、不要重复搜索；没有再调用 webSearch 查证。"
            + "禁止声称自己没有搜索工具或查不了；只有调用后确实无结果，才如实说没查到。"
            + "搜索结果用你自己的口吻转述，不要贴链接";

    /** 精简资料每条摘要截断长度：会话记忆供追问复用，省 token（全摘要喂当轮回复，精简版留作后续参考） */
    private static final int COMPACT_SNIPPET_CHARS = 180;

    private final WebSearchClient searchClient;
    private final BotSearchMemory searchMemory;

    /**
     * 每次调用时的当前时间行（含年份）：群友问「S赛 决赛 时间」这类不带年份的问题时，
     * 模型得先知道「现在是哪年」才能把 query 锚定本届（2026-11 → S16）；实测上下文时间行
     * 没有年份时推不出来，裸 query 会搜回混合往届的结果。多轮工具循环里每轮重取，始终最新
     */
    private static final DateTimeFormatter NOW_CN = DateTimeFormatter.ofPattern("yyyy年M月d日 E HH:mm", Locale.CHINA);

    public BotWebSearchTool(WebSearchClient searchClient, BotSearchMemory searchMemory) {
        this.searchClient = searchClient;
        this.searchMemory = searchMemory;
    }

    /**
     * 工具入口：返回编号列表文本（当前时间/日期/摘要/来源）；无结果返回提示语让模型自然降级
     * （用已有知识答或坦白不知道），不抛异常——异常会被外层 decide 兜底成整轮回复失败，太重。
     * 默认提供方 DeepSeek 搜索吃自然语言问句也吃关键词，描述兼顾两种写法；赛事/新闻带届次/年份
     * 限定更准（裸「S赛 冠军」会搜回历届列表），after: 运算符可限定发布时间
     */
    @Tool(description = "联网搜索实时信息（天气、新闻、价格、赛事比分等）。"
            + "query 用简洁关键词或自然语言问句均可；"
            + "赛事、新闻类尽量带上届次/赛季/年份限定词（如「S16 半决赛」而不是「英雄联盟 决赛」）；"
            + "若问题没写明年份/届次，先按当前时间推算并补进关键词再查"
            + "（如 2026 年 11 月的「S赛 决赛 时间」应查「S16 决赛 时间」）；"
            + "可用 after:YYYY-MM-DD 限定只要该日期之后发布的结果（查近期赛果/新闻时有用）；"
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
        searchMemory.remember(query, compact(results)); // 精简资料留作追问参考，避免二次搜索
        log.info("[webSearch] query={}\n{}", query, feed);
        return feed;
    }

    /** 精简资料（存会话记忆）：标题+日期+摘要前 180 字，比全摘要省 token，追问时拼进系统提示词复用 */
    private static String compact(List<WebSearchResult> results) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < results.size(); i++) {
            WebSearchResult r = results.get(i);
            sb.append(i + 1).append(". ").append(r.title());
            if (notBlank(r.publishedDate())) {
                sb.append("（").append(r.publishedDate()).append("）");
            }
            sb.append(": ").append(clip(r.snippet())).append('\n');
        }
        return sb.toString().trim();
    }

    private static String clip(String s) {
        if (s == null || s.isBlank()) {
            return "";
        }
        String t = s.trim();
        return t.length() <= COMPACT_SNIPPET_CHARS ? t : t.substring(0, COMPACT_SNIPPET_CHARS) + "...";
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
