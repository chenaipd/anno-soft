package com.annosoft.rag.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * RAG 知识库模块配置项，前缀 anno.rag（record 构造器绑定）。
 * <p>
 * embedding 模型端点不在本模块配置——复用 spring.ai.openai.embedding.*
 * （base-url/api-key/options.model 单独覆盖，chat 仍走 DeepSeek）。
 * 注意 embedding 维度锁定：换 embedding 模型后已有向量全部作废，需删库文件重新入库。
 *
 * @param enabled             模块总开关（默认关）：开启后装配 VectorStore 与入库/检索服务
 * @param storePath           SimpleVectorStore 持久化文件路径（相对路径基于进程工作目录）
 * @param topK                检索返回的最相近 chunk 数
 * @param similarityThreshold 相似度阈值（余弦，[-1,1]），低于此分数的 chunk 视为不相关直接丢弃；
 *                            bge-m3 下无关文本常见 0.3~0.4，相关 0.55+，默认 0.5 偏保守，召回不足可调低
 * @param chunkSize           切块目标大小（token 数，TokenTextSplitter 语义）；块太大语义被平均、检索不准，
 *                            太小丢上下文，800 为 Spring AI 默认值
 */
@ConfigurationProperties(prefix = "anno.rag")
public record AnnoRagProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("data/rag/vector-store.json") String storePath,
        @DefaultValue("5") int topK,
        @DefaultValue("0.5") double similarityThreshold,
        @DefaultValue("800") int chunkSize) {
}