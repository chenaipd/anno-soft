package com.annosoft.rag;

import com.annosoft.rag.config.AnnoRagProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.core.io.Resource;

import java.io.File;
import java.util.List;
import java.util.UUID;

/**
 * 入库管道：Tika 抽文本 → TokenTextSplitter 切块 → embedding 向量化 → 写 VectorStore → 落盘。
 * <p>
 * 每个 chunk 的 metadata 带 docId（删除整篇文档时按它过滤）与 source（来源文件名，检索结果展示用）。
 * 入库/删除都 synchronized：SimpleVectorStore 的内存 Map 与 JSON 落盘不是原子操作，
 * 并发写会丢更新；个人项目流量下串行足够，不引入更重的锁方案。
 */
public class KnowledgeIngestService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeIngestService.class);

    /**
     * chunk metadata key：所属文档 id
     */
    public static final String META_DOC_ID = "docId";
    /**
     * chunk metadata key：来源文件名
     */
    public static final String META_SOURCE = "source";

    private final SimpleVectorStore vectorStore;
    private final AnnoRagProperties props;
    private final TokenTextSplitter splitter;

    public KnowledgeIngestService(SimpleVectorStore vectorStore, AnnoRagProperties props) {
        this.vectorStore = vectorStore;
        this.props = props;
        this.splitter = TokenTextSplitter.builder().withChunkSize(props.chunkSize()).build();
    }

    /**
     * 入库结果：docId 供业务侧登记元数据表，chunkCount 供展示
     */
    public record IngestResult(String docId, int chunkCount) {
    }

    public synchronized IngestResult ingest(String fileName, Resource resource) {
        List<Document> parsed = new TikaDocumentReader(resource).get();
        List<Document> chunks = splitter.apply(parsed);
        if (chunks.isEmpty()) {
            throw new IllegalArgumentException("文档解析后无有效文本: " + fileName);
        }
        String docId = UUID.randomUUID().toString().replace("-", "");
        for (Document chunk : chunks) {
            chunk.getMetadata().put(META_DOC_ID, docId);
            chunk.getMetadata().put(META_SOURCE, fileName);
        }
        vectorStore.add(chunks);
        save();
        log.info("知识库入库: file={}, docId={}, chunks={}", fileName, docId, chunks.size());
        return new IngestResult(docId, chunks.size());
    }

    /**
     * 按 docId 删除整篇文档的全部 chunk（metadata 过滤删除，SimpleVectorStore 内存遍历实现）。
     * <p>
     * 直接调 {@link SimpleVectorStore#doDelete(org.springframework.ai.vectorstore.filter.Filter.Expression)}
     * 跳过 AbstractObservationVectorStore.delete 的观测上下文构造：后者会调 embeddingModel.dimensions()，
     * 而 OpenAiEmbeddingModel 继承的默认实现在维度未缓存时会发真实 HTTP embedding 请求，
     * embedding 端不可用（缺 key / 401 / 402 / 网络异常）时会导致纯本地删除也报错。
     */
    public synchronized void delete(String docId) {
        vectorStore.doDelete(new FilterExpressionBuilder().eq(META_DOC_ID, docId).build());
        save();
        log.info("知识库删除: docId={}", docId);
    }

    private void save() {
        File file = new File(props.storePath());
        File parent = file.getAbsoluteFile().getParentFile();
        if (!parent.exists() && !parent.mkdirs()) {
            throw new IllegalStateException("无法创建向量库目录: " + parent);
        }
        vectorStore.save(file);
    }
}