package com.annosoft.server.knowledge.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 知识库文档登记（knowledge_doc）：只管元信息（文件名/chunk 数/大小），
 * 向量本体在 SimpleVectorStore 的 JSON 文件里，doc_id 是两边关联的键
 * （chunk metadata 的 docId 与本表 doc_id 一致，删除时按它过滤删向量）。
 */
@Data
@TableName("knowledge_doc")
public class KnowledgeDocEntity {

    /** 自增主键 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 文档 id（入库时生成的 UUID，向量 chunk metadata 按它关联） */
    private String docId;

    /** 上传时的原始文件名 */
    private String fileName;

    /** 切块后的 chunk 数 */
    private Integer chunkCount;

    /** 文件字节数 */
    private Long fileSize;

    /** 入库时间 */
    private LocalDateTime createTime;
}