package com.annosoft.server.knowledge.vo;

/**
 * RAG 知识库健康状态 VO（不含密钥）
 */
public record KnowledgeStatusVO(
        boolean ragEnabled,
        boolean ragStoreReady,
        String storePath,
        String embeddingModel,
        long docCount,
        long chunkCount) {
}
