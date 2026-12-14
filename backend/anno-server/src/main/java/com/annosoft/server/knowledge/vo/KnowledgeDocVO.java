package com.annosoft.server.knowledge.vo;

import com.annosoft.server.knowledge.persistence.KnowledgeDocEntity;

import java.time.LocalDateTime;

/**
 * 知识库文档列表项
 */
public record KnowledgeDocVO(
        Long id,
        String fileName,
        Integer chunkCount,
        Long fileSize,
        LocalDateTime createTime) {

    public static KnowledgeDocVO from(KnowledgeDocEntity entity) {
        return new KnowledgeDocVO(entity.getId(), entity.getFileName(),
                entity.getChunkCount(), entity.getFileSize(), entity.getCreateTime());
    }
}