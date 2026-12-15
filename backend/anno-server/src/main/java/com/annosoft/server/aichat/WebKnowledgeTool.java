package com.annosoft.server.aichat;

import com.annosoft.rag.KnowledgeSearchService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Web 聊天的知识库检索工具（agentic RAG，与群聊 BotKnowledgeTool 同模式）：
 * 模型自主决定查不查——闲聊/通用问题零 embedding 调用，涉及知识库内容才检索。
 * anno.rag.enabled=false 时本 Bean 不存在，聊天链路无此工具、行为与从前一致。
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "anno.rag", name = "enabled", havingValue = "true")
public class WebKnowledgeTool {

    private final KnowledgeSearchService searchService;

    public WebKnowledgeTool(KnowledgeSearchService searchService) {
        this.searchService = searchService;
    }

    /**
     * 工具入口：返回格式化的参考资料文本；无命中返回明确提示让模型自然降级（坦白不知道），
     * 不抛异常——检索故障已由 ResilientVectorStore 兜成空结果（口径同 BotKnowledgeTool）
     */
    @Tool(description = "检索本地知识库（管理员上传的文档资料）。"
            + "当问题涉及知识库里可能有的内容（如个人经历、项目细节、上传文档里写了什么）时调用；"
            + "query 用问题的核心关键词或简短问句。"
            + "打招呼、常识、通用技术问题不要调用；"
            + "检索无结果时如实说明不知道，不要编造")
    public String knowledgeSearch(String query) {
        String feed = searchService.searchAsContext(query);
        log.info("[knowledgeSearch] query={}\n{}", query, feed);
        return feed;
    }
}