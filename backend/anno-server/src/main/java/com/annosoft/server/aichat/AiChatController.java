package com.annosoft.server.aichat;

import jakarta.validation.constraints.NotBlank;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import org.springframework.ai.chat.client.ChatClient;
import tools.jackson.databind.ObjectMapper;

/**
 * AI 流式聊天接口（Spring AI 2.x + OpenAI 兼容协议）。
 * <p>
 * ChatClient 由 Spring AI 自动装配（ChatClient.Builder），模型端点由
 * spring.ai.openai.base-url / api-key 配置——换供应商只改 yml，代码零改动。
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

    private final ChatClient chatClient;
    /** rag 模块开启时存在：每次提问自动检索知识库拼进 prompt；关闭时为 null，行为与从前一致 */
    private final QuestionAnswerAdvisor knowledgeAdvisor;

    public AiChatController(ChatClient.Builder chatClientBuilder,
                            ObjectProvider<QuestionAnswerAdvisor> knowledgeAdvisor) {
        this.chatClient = chatClientBuilder.build();
        this.knowledgeAdvisor = knowledgeAdvisor.getIfAvailable();
    }

    public record AiChatRequest(@NotBlank(message = "不能为空") String message) {
    }

    /**
     * 流式聊天：POST /api/ai/chat/stream，body {"message": "你好"}
     */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> chatStream(@RequestBody @Validated AiChatRequest request) {
        ChatClient.ChatClientRequestSpec spec = chatClient.prompt().user(request.message());
        if (knowledgeAdvisor != null) {
            spec = spec.advisors(knowledgeAdvisor);
        }
        return spec.stream()
                .content()
                .map(AiChatController::encodeToken);
    }

    private static String encodeToken(String token) {
        return JSON.writeValueAsString(token);
    }
}
