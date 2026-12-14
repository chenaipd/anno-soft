package com.annosoft.server.knowledge.service;

import com.annosoft.common.exception.BusinessException;
import com.annosoft.common.result.ErrorCode;
import com.annosoft.rag.KnowledgeIngestService;
import com.annosoft.server.knowledge.persistence.KnowledgeDocEntity;
import com.annosoft.server.knowledge.persistence.KnowledgeDocMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 知识库文档管理：上传入库（向量 + 元数据登记）、列表、删除（向量 + 登记一起删）。
 * anno.rag.enabled=false 时本 Bean 与 starter 侧服务均不存在，管理接口 404，行为回到从前。
 * <p>
 * 一致性口径：先写向量再登记元数据——登记失败时向量成为无主 chunk（检索仍可见但列表不可管），
 * 个人项目可接受；反向（先登记后向量）失败会留下「列表有、检索无」的假文档，更误导。
 */
@Slf4j
@Service
@ConditionalOnProperty(prefix = "anno.rag", name = "enabled", havingValue = "true")
public class KnowledgeManageService {

    private final KnowledgeIngestService ingestService;
    private final KnowledgeDocMapper docMapper;

    public KnowledgeManageService(KnowledgeIngestService ingestService, KnowledgeDocMapper docMapper) {
        this.ingestService = ingestService;
        this.docMapper = docMapper;
    }

    public KnowledgeDocEntity upload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "上传文件为空");
        }
        String fileName = file.getOriginalFilename();
        KnowledgeIngestService.IngestResult result;
        try {
            result = ingestService.ingest(fileName, file.getResource());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            log.error("知识库入库失败: file={}", fileName, e);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "文档解析或向量化失败: " + e.getMessage());
        }
        KnowledgeDocEntity entity = new KnowledgeDocEntity();
        entity.setDocId(result.docId());
        entity.setFileName(fileName);
        entity.setChunkCount(result.chunkCount());
        entity.setFileSize(file.getSize());
        entity.setCreateTime(LocalDateTime.now());
        docMapper.insert(entity);
        return entity;
    }

    public List<KnowledgeDocEntity> list() {
        return docMapper.selectList(new LambdaQueryWrapper<KnowledgeDocEntity>()
                .orderByDesc(KnowledgeDocEntity::getId));
    }

    public void delete(long id) {
        KnowledgeDocEntity entity = docMapper.selectById(id);
        if (entity == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文档不存在: " + id);
        }
        ingestService.delete(entity.getDocId());
        docMapper.deleteById(id);
    }
}