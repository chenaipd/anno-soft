package com.annosoft.server.aichat;

import com.annosoft.common.exception.BusinessException;
import com.annosoft.common.result.ErrorCode;
import com.openai.client.OpenAIClient;
import com.openai.client.OpenAIClientAsync;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.setup.OpenAiSetup;
import org.springframework.stereotype.Component;

import java.net.InetSocketAddress;
import java.net.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Web 聊天多供应商路由：启动期为每个模型构建独立 ChatClient（sync+async 双客户端，
 * 与 Spring AI 自动装配同构，stream() 依赖 async 客户端）。海外端点按模型独立代理，
 * 国内直连，不动 JVM 全局代理。bot 侧仍用自动装配的 ChatClient.Builder，不受本类影响。
 */
@Component
public class ChatModelRegistry {

    /** 下拉选项（不含端点与 key，供接口对外暴露） */
    public record Option(String id, String label) {
    }

    private final List<Option> options;
    private final Map<String, ChatClient> clients;

    public ChatModelRegistry(ChatModelProperties properties) {
        Map<String, ChatClient> built = new LinkedHashMap<>();
        List<Option> opts = new ArrayList<>();
        for (ChatModelProperties.Model model : properties.models()) {
            built.put(model.id(), buildClient(model));
            opts.add(new Option(model.id(), model.label()));
        }
        this.clients = Collections.unmodifiableMap(built);
        this.options = List.copyOf(opts);
    }

    public List<Option> options() {
        return options;
    }

    public String defaultModel() {
        return options.getFirst().id();
    }

    public ChatClient client(String modelId) {
        ChatClient client = clients.get(modelId);
        if (client == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "未知的聊天模型: " + modelId);
        }
        return client;
    }

    private static ChatClient buildClient(ChatModelProperties.Model model) {
        Proxy proxy = parseProxy(model.proxy());
        OpenAIClient sync = OpenAiSetup.setupSyncClient(model.baseUrl(), model.apiKey(), null, null, null, null,
                false, false, model.id(), Duration.ofSeconds(60), 3, proxy, Map.of(),
                ObservationRegistry.NOOP, null, List.of());
        OpenAIClientAsync async = OpenAiSetup.setupAsyncClient(model.baseUrl(), model.apiKey(), null, null, null, null,
                false, false, model.id(), Duration.ofSeconds(60), 3, proxy, Map.of(),
                ObservationRegistry.NOOP, null, List.of());
        OpenAiChatModel chatModel = OpenAiChatModel.builder()
                .openAiClient(sync)
                .openAiClientAsync(async)
                .toolCallingManager(ToolCallingManager.builder().build())
                .options(OpenAiChatOptions.builder().model(model.id()).build())
                .build();
        return ChatClient.create(chatModel);
    }

    private static Proxy parseProxy(String proxy) {
        if (proxy == null || proxy.isBlank()) {
            return null;
        }
        int colon = proxy.lastIndexOf(':');
        String host = proxy.substring(0, colon);
        int port = Integer.parseInt(proxy.substring(colon + 1));
        return new Proxy(Proxy.Type.HTTP, new InetSocketAddress(host, port));
    }
}