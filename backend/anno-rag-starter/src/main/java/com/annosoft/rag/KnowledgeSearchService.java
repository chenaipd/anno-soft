package com.annosoft.rag;

import com.annosoft.rag.config.AnnoRagProperties;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.List;

/**
 * 相似度检索：问题向量化 → top-k + 阈值过滤 → 格式化成「参考资料」文本。
 * 输出同时供两条链路消费：Web 问答的 Advisor 与 QQ 机器人的 @Tool 知识工具，
 * 保证两端看到的知识格式一致。
 */
public class KnowledgeSearchService {

    private final VectorStore vectorStore;
    private final AnnoRagProperties props;

    public KnowledgeSearchService(VectorStore vectorStore, AnnoRagProperties props) {
        this.vectorStore = vectorStore;
        this.props = props;
    }

    public List<Document> search(String query) {
        return vectorStore.similaritySearch(SearchRequest.builder()
                .query(query)
                .topK(props.topK())
                .similarityThreshold(props.similarityThreshold())
                .build());
    }

    /** 检索并格式化；无命中返回明确提示，避免模型把空资料当成"知识库里没有"之外的自由发挥 */
    public String searchAsContext(String query) {
        List<Document> docs = search(query);
        if (docs.isEmpty()) {
            return "知识库中没有找到与该问题相关的资料。";
        }
        StringBuilder sb = new StringBuilder("以下是知识库中检索到的参考资料：\n");
        for (int i = 0; i < docs.size(); i++) {
            Document doc = docs.get(i);
            Object source = doc.getMetadata().get(KnowledgeIngestService.META_SOURCE);
            sb.append("\n【资料").append(i + 1).append("】");
            if (source != null) {
                sb.append("（来源: ").append(source).append("）");
            }
            sb.append('\n').append(doc.getText()).append('\n');
        }
        return sb.toString();
    }
}