package com.annosoft.server.bot.chat;

import com.annosoft.onebot.client.OneBotClient;
import com.annosoft.onebot.event.OneBotEvent;
import com.annosoft.onebot.handler.OneBotHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.List;
import com.annosoft.server.bot.groupchat.service.BotGroupChatService;
import com.annosoft.server.bot.groupchat.service.BotProactiveSpeaker;
import com.annosoft.server.bot.music.service.BotMusicShareService;
import com.annosoft.server.bot.persona.service.BotAiPresetLoader;
import com.annosoft.server.bot.record.service.BotMessageRecorder;
import com.annosoft.server.bot.sing.service.BotSingService;
import com.annosoft.server.bot.sticker.service.BotStickerLibrary;
import com.annosoft.server.bot.tool.BotSearchMemory;
import com.annosoft.server.bot.tool.BotWebSearchTool;

/**
 * QQ 机器人应用服务（实现 starter 的 {@link OneBotHandler}）：私聊接入 AI 自动回复，
 * 群聊委托 {@link BotGroupChatService}（三层漏斗：触发过滤 → 自保闸门 → AI 哨兵决策）。
 * <p>
 * 设计要点：
 * <ul>
 *   <li>本类只编排：上下文在 {@link BotChatContextStore}（Redis）、限流在 {@link OneBotRateLimiter}
 *       （Redis）、落库在 {@link BotMessageRecorder}（MySQL）。Redis/MySQL 不可用时上下文/落库失败
 *       不阻断回复，但 AI 链路依赖 Redis 正常；</li>
 *   <li>限流 10 次/分钟/用户：QQ 协议侧账号有风控，低频回复本身就是自保；
 *       超限静默丢弃不回复（落库 status=limited），避免「回复太快」的骚扰；</li>
 *   <li>上下文按「消息条数」截断（16 条 = 8 轮问答）：AI 的注意力窗口有限，
 *       丢最旧的比一次塞全部历史更稳；失败的那一问从上下文回滚，避免污染后续对话；</li>
 *   <li>本类由 anno.onebot.enabled 开关联动启停（@ConditionalOnProperty），与 starter 同开同关。</li>
 * </ul>
 */
@Slf4j
@Service
@ConditionalOnProperty(prefix = "anno.onebot", name = "enabled", havingValue = "true")
public class QQBotAppService implements OneBotHandler {

    /**
     * 内置默认系统提示词（兜底）：bot_ai_preset 表有启用的预设时以库为准（每次调用实时查库，
     * 改库立即生效）；查库异常/未配置时用它，保证 DB 故障下 bot 仍按默认人设回复
     */
    private static final String DEFAULT_SYSTEM_PROMPT = """
            你是 Anno，一个友好的中文 AI 助手，通过 QQ 私聊与用户对话。
            回复保持简洁口语化，一般不超过 150 字；不要使用 markdown 语法。
            """;

    /**
     * AI 调用失败后的兜底回复（真实回复未产生，不入上下文，落库 status=failed）
     */
    private static final String FALLBACK_REPLY = "抱歉，我刚才没想好怎么回，请再说一次～";

    private final ChatClient chatClient;
    private final OneBotClient oneBotClient;
    private final BotChatContextStore contextStore;
    private final OneBotRateLimiter rateLimiter;
    private final BotMessageRecorder recorder;
    private final BotAiPresetLoader presetLoader;
    private final BotGroupChatService groupChatService;
    private final BotForwardReader forwardReader;
    private final BotProactiveSpeaker proactiveSpeaker;
    private final BotStickerLibrary stickerLibrary;
    private final BotWebSearchTool webSearchTool;
    private final BotSearchMemory searchMemory;
    private final BotMusicShareService musicShare;
    private final BotSingService sing;

    public QQBotAppService(ChatClient.Builder chatClientBuilder, OneBotClient oneBotClient,
                           BotChatContextStore contextStore, OneBotRateLimiter rateLimiter,
                           BotMessageRecorder recorder, BotAiPresetLoader presetLoader,
                           BotGroupChatService groupChatService, BotForwardReader forwardReader,
                           BotProactiveSpeaker proactiveSpeaker, BotStickerLibrary stickerLibrary,
                           ObjectProvider<BotWebSearchTool> webSearchTool,
                           ObjectProvider<BotSearchMemory> searchMemory,
                           ObjectProvider<BotMusicShareService> musicShare,
                           ObjectProvider<BotSingService> sing) {
        this.chatClient = chatClientBuilder.build();
        this.oneBotClient = oneBotClient;
        this.contextStore = contextStore;
        this.rateLimiter = rateLimiter;
        this.recorder = recorder;
        this.presetLoader = presetLoader;
        this.groupChatService = groupChatService;
        this.forwardReader = forwardReader;
        this.proactiveSpeaker = proactiveSpeaker;
        this.stickerLibrary = stickerLibrary;
        this.webSearchTool = webSearchTool.getIfAvailable(); // websearch 模块关闭时为 null，私聊退回无工具
        this.searchMemory = searchMemory.getIfAvailable(); // 与 webSearchTool 同生灭，关闭时 null
        this.musicShare = musicShare.getIfAvailable(); // 音乐分享关闭时为 null，私聊退回纯文字
        this.sing = sing.getIfAvailable(); // 点唱关闭/未配置时为 null，私聊退回纯文字
    }

    @Override
    public void onPrivateMessage(OneBotEvent.PrivateMessage event) {
        if (event.userId() == event.selfId()) {
            return; // 自己发的消息（reportSelfMessage 开启时才会收到），不回复；发出消息已在下方 out 时落库
        }
        String text = event.rawMessage();
        if (text.isBlank()) {
            return; // 纯图片/表情等非文本消息不处理；文本消息中的图片等段以 CQ 码文本随消息落库
        }
        if (!rateLimiter.tryAcquire(event.userId())) {
            recorder.recordPrivateIn(event, text, BotMessageRecorder.STATUS_LIMITED);
            log.info("私聊限流丢弃: userId={}, text={}", event.userId(), abbreviate(text));
            return;
        }
        // 合并转发占位码 → 拉取真实内容（限流丢弃的不拉，省 API 调用）
        String question = forwardReader.resolve(text);
        recorder.recordPrivateIn(event, question, BotMessageRecorder.STATUS_OK);
        stickerLibrary.collect(question, "private", event.userId()); // 表情库积累与是否回复无关
        // 先追加再取快照：快照包含本问；AI 调用失败按编码值回滚这一问
        String questionJson = contextStore.appendUser(event.userId(), question);
        List<Message> messages = contextStore.snapshot(event.userId());
        String reply = askAi(messages, event.userId(), questionJson);
        if (reply == null || reply.isBlank()) {
            oneBotClient.sendPrivateMsg(event.userId(), FALLBACK_REPLY);
            recorder.recordPrivateOut(event.userId(), FALLBACK_REPLY, BotMessageRecorder.STATUS_FAILED);
            return;
        }
        BotMusicShareService.ReplyWithMusic music = musicShare == null
                ? new BotMusicShareService.ReplyWithMusic(reply, null)
                : musicShare.split(reply);
        BotSingService.ReplyWithSing singReply = sing == null
                ? new BotSingService.ReplyWithSing(music.text(), null, null)
                : sing.split(music.text());
        String finalText = singReply.text();
        if (finalText.isBlank()) {
            // 只有标记没有话：私聊助手直答点歌，只发卡片/翻唱语音（群聊口径是剥空视为沉默，私聊必答）
            if (music.query() != null) {
                musicShare.sendPrivateCompanion(event.userId(), music.query());
            }
            if (singReply.query() != null) {
                sing.sendPrivateCompanion(event.userId(), singReply.query(), singReply.durationSec());
            }
            return;
        }
        contextStore.appendAssistant(event.userId(), finalText);
        oneBotClient.sendPrivateMsg(event.userId(), finalText);
        recorder.recordPrivateOut(event.userId(), finalText, BotMessageRecorder.STATUS_OK);
        log.info("私聊已回复: userId={}, 问={}, 答={}", event.userId(), abbreviate(text), abbreviate(finalText));
        if (music.query() != null) {
            musicShare.sendPrivateCompanion(event.userId(), music.query());
        }
        if (singReply.query() != null) {
            sing.sendPrivateCompanion(event.userId(), singReply.query(), singReply.durationSec());
        }
    }

    /**
     * AI 调用（秒级阻塞 IO）。事件分发线程是虚拟线程，阻塞不占用载体线程；
     * 失败时回滚本问——按追加时返回的编码值比较队尾，调用期间并发进入的新消息不会误删
     */
    private String askAi(List<Message> messages, long userId, String questionJson) {
        if (searchMemory != null) {
            searchMemory.begin("p", userId);
        }
        try {
            String system = presetLoader.loadSystemPrompt(DEFAULT_SYSTEM_PROMPT);
            if (webSearchTool != null) {
                // 能力提示由代码拼装（预设是可替换人格文本，改库不该丢功能），硬声明口径同群聊
                system += BotWebSearchTool.SEARCH_HINT;
            }
            if (musicShare != null) {
                system += BotMusicShareService.MUSIC_HINT;
            }
            if (sing != null && sing.isReady()) {
                system += BotSingService.SING_HINT;
            }
            if (searchMemory != null) {
                String recalled = searchMemory.recall();
                if (!recalled.isBlank()) {
                    system += "\n\n【你最近查到的资料】\n" + recalled;
                }
            }
            ChatClient.ChatClientRequestSpec spec = chatClient.prompt()
                    .system(system)
                    .messages(messages);
            if (webSearchTool != null) {
                spec = spec.tools(webSearchTool);
            }
            return spec.call().content();
        } catch (Exception e) {
            log.error("AI 回复失败: userId={}", userId, e);
            contextStore.rollbackLast(userId, questionJson);
            return null;
        } finally {
            if (searchMemory != null) {
                searchMemory.end();
            }
        }
    }

    @Override
    public void onGroupMessage(OneBotEvent.GroupMessage event) {
        proactiveSpeaker.rememberSelf(event.selfId()); // 主动说话模块从事件缓存 bot 自身 QQ 号
        groupChatService.handle(event);
    }

    private static String abbreviate(String text) {
        String oneLine = text.replace('\n', ' ');
        return oneLine.length() <= 50 ? oneLine : oneLine.substring(0, 50) + "...";
    }
}
