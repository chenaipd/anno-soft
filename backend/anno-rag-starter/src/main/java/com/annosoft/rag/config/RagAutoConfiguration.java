package com.annosoft.rag.config;

import com.annosoft.rag.KnowledgeIngestService;
import com.annosoft.rag.KnowledgeSearchService;
import com.annosoft.rag.ResilientVectorStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import java.io.File;

/**
 * RAG 知识库自动配置。引入本模块后需显式开启：anno.rag.enabled=true。
 * <p>
 * SimpleVectorStore 无官方 starter，这里手动装配：内存暴力检索 + JSON 文件持久化，
 * 万级 chunk 规模内延迟毫秒级，零新增基础设施。业务侧只依赖 VectorStore 接口与两个 service，
 * 后续换 Qdrant/PGVector 只动本类。
 * <p>
 * EmbeddingModel 由 openai starter 自动装配（spring.ai.openai.embedding.* 指向独立端点，
 * 如硅基流动 bge-m3），afterName 保证排在其后；未配 embedding 时条件不成立，应用照常启动。
 */
@AutoConfiguration(afterName = "org.springframework.ai.model.openai.autoconfigure.OpenAiEmbeddingAutoConfiguration")
@ConditionalOnClass(VectorStore.class)
@ConditionalOnProperty(prefix = "anno.rag", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(AnnoRagProperties.class)
public class RagAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(RagAutoConfiguration.class);

    @Bean
    @ConditionalOnBean(EmbeddingModel.class)
    @ConditionalOnMissingBean(VectorStore.class)
    public SimpleVectorStore simpleVectorStore(EmbeddingModel embeddingModel, AnnoRagProperties props) {
        SimpleVectorStore store = SimpleVectorStore.builder(embeddingModel).build();
        File file = new File(props.storePath());
        if (file.exists()) {
            store.load(file);
            log.info("向量库已从文件加载: {}", file.getAbsolutePath());
        } else {
            log.info("向量库文件不存在，初始化为空库: {}", file.getAbsolutePath());
        }
        return store;
    }

    @Bean
    @ConditionalOnMissingBean
    public KnowledgeIngestService knowledgeIngestService(SimpleVectorStore vectorStore, AnnoRagProperties props) {
        return new KnowledgeIngestService(vectorStore, props);
    }

    @Bean
    @ConditionalOnMissingBean
    public KnowledgeSearchService knowledgeSearchService(SimpleVectorStore vectorStore, AnnoRagProperties props) {
        return new KnowledgeSearchService(new ResilientVectorStore(vectorStore), props);
    }

    /** Web 问答链路用：每次提问自动检索 top-k 拼进 prompt；检索参数与 @Tool 链路共用同一套配置。
     *  检索经 ResilientVectorStore 容错——embedding 端故障降级空上下文，不中断聊天流 */
    @Bean
    @ConditionalOnMissingBean
    public QuestionAnswerAdvisor questionAnswerAdvisor(SimpleVectorStore vectorStore, AnnoRagProperties props) {
        return QuestionAnswerAdvisor.builder(new ResilientVectorStore(vectorStore))
                .searchRequest(SearchRequest.builder()
                        .topK(props.topK())
                        .similarityThreshold(props.similarityThreshold())
                        .build())
                .build();
    }
}