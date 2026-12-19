package com.annosoft.server.knowledge.controller;

import com.annosoft.common.result.R;
import com.annosoft.rag.config.AnnoRagProperties;
import com.annosoft.server.knowledge.persistence.KnowledgeDocEntity;
import com.annosoft.server.knowledge.persistence.KnowledgeDocMapper;
import com.annosoft.server.knowledge.vo.KnowledgeStatusVO;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 知识库健康态轻量查询接口：兼容 anno.rag.enabled=false 与 anno.mybatis.enabled=false
 */
@Slf4j
@RestController
@RequestMapping("/api/knowledge")
public class KnowledgeStatusController {

    private final ObjectProvider<AnnoRagProperties> ragPropertiesProvider;
    private final ObjectProvider<KnowledgeDocMapper> docMapperProvider;
    private final Environment environment;

    public KnowledgeStatusController(ObjectProvider<AnnoRagProperties> ragPropertiesProvider,
                                     ObjectProvider<KnowledgeDocMapper> docMapperProvider,
                                     Environment environment) {
        this.ragPropertiesProvider = ragPropertiesProvider;
        this.docMapperProvider = docMapperProvider;
        this.environment = environment;
    }

    @GetMapping("/status")
    public R<KnowledgeStatusVO> status() {
        AnnoRagProperties ragProps = ragPropertiesProvider.getIfAvailable();
        boolean ragEnabled = ragProps != null && ragProps.enabled();
        String storePath = ragProps != null && ragProps.storePath() != null && !ragProps.storePath().isBlank()
                ? ragProps.storePath()
                : environment.getProperty("anno.rag.store-path", "data/rag/vector-store.json");
        boolean ragStoreReady = ragEnabled && Files.isRegularFile(Path.of(storePath));
        String embeddingModel = environment.getProperty("spring.ai.openai.embedding.options.model", "");

        long docCount = 0L;
        long chunkCount = 0L;
        KnowledgeDocMapper mapper = docMapperProvider.getIfAvailable();
        if (mapper != null) {
            try {
                List<KnowledgeDocEntity> docs = mapper.selectList(
                        new QueryWrapper<KnowledgeDocEntity>().select("chunk_count"));
                docCount = docs.size();
                for (KnowledgeDocEntity doc : docs) {
                    if (doc != null && doc.getChunkCount() != null) {
                        chunkCount += doc.getChunkCount();
                    }
                }
            } catch (Exception e) {
                log.warn("读取 knowledge_doc 状态失败，回退 0: {}", e.getMessage());
            }
        }
        return R.ok(new KnowledgeStatusVO(ragEnabled, ragStoreReady, storePath, embeddingModel, docCount, chunkCount));
    }
}
