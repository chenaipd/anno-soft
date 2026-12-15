package com.annosoft.server.settings.service;

import com.annosoft.rag.config.AnnoRagProperties;
import com.annosoft.server.settings.model.FieldMeta;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.annosoft.server.settings.model.FieldMeta.Type.BOOL;
import static com.annosoft.server.settings.model.FieldMeta.Type.DECIMAL;
import static com.annosoft.server.settings.model.FieldMeta.Type.INT;
import static com.annosoft.server.settings.model.FieldMeta.Type.TEXT;

/**
 * RAG 知识库域：检索 advisor 启动期装配，全部重启生效。
 */
@Component
@Order(80)
public class RagSettingsDomain implements SettingsDomain {

    @Override
    public String key() {
        return "rag";
    }

    @Override
    public String title() {
        return "RAG 知识库";
    }

    @Override
    public String description() {
        return "文档入库 + 知识工具检索（Web/群聊均模型自主决定查不查）；全部重启生效，换 embedding 模型需删向量文件重入库";
    }

    @Override
    public String prefix() {
        return "anno.rag";
    }

    @Override
    public Class<?> shape() {
        return AnnoRagProperties.class;
    }

    @Override
    public List<FieldMeta> fields() {
        return List.of(
                FieldMeta.of("enabled", "RAG 开关", BOOL, "Web/群聊知识工具；Bean 装配需重启").needsRestart(),
                FieldMeta.of("store-path", "向量落盘路径", TEXT, "相对工作目录；换 embedding 模型需删此文件全量重入库").needsRestart(),
                FieldMeta.of("top-k", "检索条数", INT, "返回最相近的 chunk 数").range(1, 20).needsRestart(),
                FieldMeta.of("similarity-threshold", "相似度阈值", DECIMAL, "低于此分数的 chunk 丢弃；召回不足可调低").range(0, 1).needsRestart(),
                FieldMeta.of("chunk-size", "切块大小（token）", INT, "太大语义被平均、太小丢上下文").range(100, 4000).needsRestart());
    }
}