package com.annosoft.server.settings.model;

import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * AI 模型端点域绑定形状（前缀 spring.ai.openai）：Spring AI 原生配置无自定义 record，
 * 按 application.yml 实际使用的键定义管理侧形状——chat 复用顶层 base-url/api-key，
 * 模型名在 chat.options.model；embedding 独立端点。全部重启生效（ChatClient 构造期装配）。
 * 换 embedding 模型需删 data/rag/vector-store.json 全量重入库（维度锁定）。
 */
public record AiEndpointSettings(
        @DefaultValue("https://api.deepseek.com") String baseUrl,
        @DefaultValue("") String apiKey,
        @DefaultValue Chat chat,
        @DefaultValue Embedding embedding) {

    public record Chat(@DefaultValue Options options) {
        public record Options(@DefaultValue("deepseek-chat") String model) {
        }
    }

    public record Embedding(
            @DefaultValue("https://open.bigmodel.cn/api/paas/v4") String baseUrl,
            @DefaultValue("") String apiKey,
            @DefaultValue Options options) {
        public record Options(@DefaultValue("Embedding-3") String model) {
        }
    }
}