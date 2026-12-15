package com.annosoft.server.aichat;

import com.annosoft.common.result.R;
import jakarta.validation.constraints.NotBlank;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import org.springframework.ai.chat.client.ChatClient;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * AI 流式聊天接口（Spring AI 2.x + OpenAI 兼容协议）。
 * <p>
 * 对话模型由 ChatModelRegistry 按 anno.ai.chat.models 白名单路由（前端下拉框选择，
 * 每项独立端点/key/代理）；不传 model 用列表首项。bot 侧不走本接口，仍用自动装配端点。
 * <p>
 * 要点：
 * <ul>
 *   <li>POST + JSON body（消息可能很长且含特殊字符，放 body 比拼 URL 参数规范）；</li>
 *   <li>返回 Flux&lt;String&gt; + text/event-stream（SSE）：token 到一个推一个，不用等整段生成完；</li>
 *   <li>每个 SSE 事件的 data 是 JSON 编码后的字符串（前端 JSON.parse 还原）。
 *       不能把裸 token 直接放进 data——Spring MVC 的 SSE 编码不转义换行，token 含 "\n"
 *       时线上出现 "data:\n\n"，与事件结束的空行无法区分，前端解析会丢失空行导致
 *       markdown 标题/分段错乱（### 渲染不出来的根因）。JSON 编码后换行变成 \n 转义序列。
 *       注意不能用 Hutool JSONUtil.toJsonStr——它对普通 String 不加引号不转义；</li>
 *   <li>模型调用是长阻塞 IO，配合 spring.threads.virtual.enabled 虚拟线程可支撑大量并发流。</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/ai")
@Validated
public class AiChatController {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final ChatModelRegistry modelRegistry;
    /** rag 模块开启时存在：知识库检索工具，模型自主决定查不查；关闭时为 null，无此工具 */
    private final WebKnowledgeTool knowledgeTool;

    public AiChatController(ChatModelRegistry modelRegistry,
                            ObjectProvider<WebKnowledgeTool> knowledgeTool) {
        this.modelRegistry = modelRegistry;
        this.knowledgeTool = knowledgeTool.getIfAvailable();
    }

    public record AiChatRequest(@NotBlank(message = "不能为空") String message, String model) {
    }

    /** 可选对话模型列表（前端下拉框数据源，不含端点与 key） */
    @GetMapping("/models")
    public R<List<ChatModelRegistry.Option>> models() {
        return R.ok(modelRegistry.options());
    }

    /**
     * 流式聊天：POST /api/ai/chat/stream，body {"message": "你好", "model": "可选，白名单内模型id"}
     */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> chatStream(@RequestBody @Validated AiChatRequest request) {
        String modelId = request.model() == null || request.model().isBlank()
                ? modelRegistry.defaultModel()
                : request.model();
        ChatClient chatClient = modelRegistry.client(modelId);
        ChatClient.ChatClientRequestSpec spec = chatClient.prompt().user(request.message());
        if (knowledgeTool != null) {
            spec = spec.tools(knowledgeTool);
        }
        return spec.stream()
                .content()
                .map(AiChatController::encodeToken);
    }

    private static String encodeToken(String token) {
        return JSON.writeValueAsString(token);
    }
}