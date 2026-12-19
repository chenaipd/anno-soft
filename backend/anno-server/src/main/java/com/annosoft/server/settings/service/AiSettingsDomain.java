package com.annosoft.server.settings.service;

import com.annosoft.server.settings.model.AiEndpointSettings;
import com.annosoft.server.settings.model.FieldMeta;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.annosoft.server.settings.model.FieldMeta.Type.SECRET;
import static com.annosoft.server.settings.model.FieldMeta.Type.TEXT;

/**
 * AI 模型端点域：ChatClient 各消费方构造期装配，全部重启生效。
 * chat 复用顶层 base-url/api-key（DeepSeek），embedding 独立端点（硅基流动 bge-m3）。
 */
@Component
@Order(90)
public class AiSettingsDomain implements SettingsDomain {

    @Override
    public String key() {
        return "ai";
    }

    @Override
    public String title() {
        return "AI 模型端点";
    }

    @Override
    public String description() {
        return "OpenAI 兼容协议端点与模型名；全部重启生效，key 留空保持原值";
    }

    @Override
    public String prefix() {
        return "spring.ai.openai";
    }

    @Override
    public Class<?> shape() {
        return AiEndpointSettings.class;
    }

    @Override
    public List<FieldMeta> fields() {
        return List.of(
                FieldMeta.of("base-url", "Chat 端点", TEXT, "如 https://api.deepseek.com；本地 Ollama 填 http://localhost:11434").needsRestart(),
                FieldMeta.of("api-key", "Chat API Key", SECRET, "留空保持原值；本地推荐环境变量 AI_API_KEY 注入").needsRestart(),
                FieldMeta.of("chat.options.model", "Chat 模型", TEXT, "deepseek-chat / deepseek-reasoner / qwen3:8b 等").needsRestart(),
                FieldMeta.of("embedding.base-url", "Embedding 端点", TEXT, "必须带 /v1 完整前缀（Spring AI 2.0 不自动补）；硅基流动国内站为 https://api.siliconflow.cn/v1").needsRestart(),
                FieldMeta.of("embedding.api-key", "Embedding API Key", SECRET, "留空保持原值；环境变量 EMBEDDING_API_KEY").needsRestart(),
                FieldMeta.of("embedding.options.model", "Embedding 模型", TEXT, "换模型维度变化，需删向量文件全量重入库").needsRestart());
    }
}