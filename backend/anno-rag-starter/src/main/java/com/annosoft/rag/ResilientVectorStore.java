package com.annosoft.rag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;

import java.util.List;

/**
 * 检索容错装饰器：embedding 端故障（余额不足/网络/鉴权）时检索降级为空结果，
 * 聊天流不中断（QuestionAnswerAdvisor 拿到空上下文照常提问）；
 * 入库/删除原样透传——写路径失败必须暴露，不能静默吞掉。
 */
public class ResilientVectorStore implements VectorStore {

    private static final Logger log = LoggerFactory.getLogger(ResilientVectorStore.class);

    private final VectorStore delegate;

    public ResilientVectorStore(VectorStore delegate) {
        this.delegate = delegate;
    }

    @Override
    public List<Document> similaritySearch(SearchRequest request) {
        try {
            return delegate.similaritySearch(request);
        } catch (Exception e) {
            log.warn("知识库检索失败，降级为无知识上下文: {}", e.toString());
            return List.of();
        }
    }

    @Override
    public void add(List<Document> documents) {
        delegate.add(documents);
    }

    @Override
    public void delete(List<String> idList) {
        delegate.delete(idList);
    }

    @Override
    public void delete(Filter.Expression filterExpression) {
        delegate.delete(filterExpression);
    }
}