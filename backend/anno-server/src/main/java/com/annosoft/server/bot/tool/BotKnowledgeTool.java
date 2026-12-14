package com.annosoft.server.bot.tool;

import com.annosoft.rag.KnowledgeSearchService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 群聊 AI 的知识库检索工具（agentic RAG）：与 BotWebSearchTool 并列挂载，模型自主决定查不查。
 * 群聊大部分消息是闲聊，不做 Advisor 式无脑注入——检索结果会污染人格提示词、诱导不该说话时说话，
 * 工具模式与「模型自主决策 + NO_REPLY 沉默」的设计一致。
 * anno.rag.enabled=false 时本 Bean 不存在，AI 链路无此工具、行为与从前一致。
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "anno.rag", name = "enabled", havingValue = "true")
public class BotKnowledgeTool {

    private final KnowledgeSearchService searchService;

    public BotKnowledgeTool(KnowledgeSearchService searchService) {
        this.searchService = searchService;
    }

    /**
     * 工具入口：返回格式化的参考资料文本；无命中返回明确提示让模型自然降级（坦白不知道），
     * 不抛异常——异常会被外层 decide 兜底成整轮回复失败，太重（口径同 webSearch）
     */
    @Tool(description = "检索本地知识库（管理员上传的文档资料）。"
            + "当问题涉及知识库里的内容（如群友问「之前上传的文档里怎么说」「资料里那个配置是什么」）时调用；"
            + "query 用问题的核心关键词或简短问句。"
            + "闲聊、实时信息（天气/新闻/比分，那个用联网搜索）不要调用；"
            + "检索无结果时如实说明不知道，不要编造")
    public String knowledgeSearch(String query) {
        String feed = searchService.searchAsContext(query);
        log.info("[knowledgeSearch] query={}\n{}", query, feed);
        return feed;
    }
}