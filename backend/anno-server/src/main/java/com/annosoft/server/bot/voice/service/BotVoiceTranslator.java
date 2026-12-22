package com.annosoft.server.bot.voice.service;

import com.annosoft.onebot.client.OneBotClient;
import com.annosoft.server.bot.groupchat.service.BotGroupChatStore;
import com.annosoft.server.bot.record.service.BotMessageRecorder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * 日语语音中文字幕（语音发送成功后异步翻译补发，同表情/画图 companion 策略）：
 * <ul>
 *   <li>独立翻译调用：不压在人格决策上（决策提示词保持纯粹），固定指令只输出译文，
 *       覆盖率不依赖模型标记服从度；每条语音至多一次，调用量天然受群聊闸门约束，无需独立限额；</li>
 *   <li>零上下文污染：字幕是系统行为不是 bot 的话——刻意不 appendAssistant，上下文只记日语原文。
 *       若译文进上下文，双语自我示范会 few-shot 带偏模型语言（中文回复经 auto 路由走 edge，
 *       丢克隆音色），还会双倍挤占上下文窗口/maxTokens；</li>
 *   <li>仅日语语音触发：复用 {@link BotVoiceSpeaker#hasJapanese} 假名占比判据，
 *       中文语音（edge 通道）群友本来就懂，不翻译；</li>
 *   <li>补发形态：[CQ:reply,id=语音消息id] 引用语音，字幕与语音在 QQ 里视觉绑定；
 *       不过闸门（语音已记账）、失败只落库 failed 不影响已发出的语音；</li>
 *   <li>reply 触发闭环：rememberOwnMessage 记字幕消息 id——群友大概率回复中文字幕搭话，
 *       记了才命中 REPLY 触发；AI 在快照里看到的仍是自己的日语原文，语义闭环不受影响。</li>
 * </ul>
 */
@Slf4j
@Service
@ConditionalOnProperty(prefix = "anno.voice", name = {"enabled", "translate-enabled"}, havingValue = "true")
@ConditionalOnBooleanProperty(prefix = "anno.onebot", name = "enabled")
public class BotVoiceTranslator {

    /**
     * 翻译输出上限（token）：日语原文 ≤60 字，译文更短，256 足够富余
     */
    private static final int TRANSLATE_MAX_TOKENS = 256;

    /**
     * 落库/日志里的字幕留痕前缀（消息表不喂 AI，落库零污染）
     */
    private static final String LOG_TOKEN = "[翻译]";

    /**
     * 固定翻译指令（代码持有，不依赖人格预设）：口语化、保留语气、只输出译文
     */
    private static final String TRANSLATE_PROMPT = """
            你是字幕翻译。把用户消息里的日语台词翻译成中文，要求：
            1. 自然口语，保留原文的语气与情绪（调侃、低落、开心等），像群里随口说的话；
            2. 只输出译文本身：不要解释、不要前缀、不要引号、不要 markdown；
            3. 人名、作品名等专有名词可保留原文；译文不超过 80 字。
            """;

    private final ChatClient chatClient;
    private final OneBotClient oneBotClient;
    private final BotMessageRecorder recorder;
    private final BotGroupChatStore store;

    public BotVoiceTranslator(ChatClient.Builder chatClientBuilder, OneBotClient oneBotClient,
                              BotMessageRecorder recorder, BotGroupChatStore store) {
        this.chatClient = chatClientBuilder.build();
        this.oneBotClient = oneBotClient;
        this.recorder = recorder;
        this.store = store;
    }

    /**
     * 语音发送成功后补发中文字幕。dryRun 沿用调试约定：不调翻译（零 token），只打日志/落库 dry_run
     *
     * @param spoken         语音说的日语原文（上下文记的同一份文本）
     * @param voiceMessageId 语音消息 id（字幕引用它；dry-run 传 0）
     */
    public void sendCompanion(long groupId, long selfId, String spoken, long voiceMessageId, boolean dryRun) {
        if (!BotVoiceSpeaker.hasJapanese(spoken)) {
            return; // 中文语音不需要字幕
        }
        if (dryRun) {
            recorder.recordGroupOut(selfId, groupId, LOG_TOKEN, 0, BotMessageRecorder.STATUS_DRY_RUN);
            log.info("[dry-run] 语音翻译未生成: groupId={}, 原文={}", groupId, spoken);
            return;
        }
        Thread.ofVirtual().name("voice-trans-").start(() -> translateAndSend(groupId, selfId, spoken, voiceMessageId));
    }

    private void translateAndSend(long groupId, long selfId, String spoken, long voiceMessageId) {
        String translation;
        try {
            translation = chatClient.prompt()
                    .system(TRANSLATE_PROMPT)
                    .user(spoken)
                    .options(ChatOptions.builder().maxTokens(TRANSLATE_MAX_TOKENS))
                    .call().content();
        } catch (Exception e) {
            log.warn("语音翻译调用失败(语音已发出，字幕缺失): groupId={}", groupId, e);
            translation = null;
        }
        if (translation == null || translation.isBlank()) {
            recorder.recordGroupOut(selfId, groupId, LOG_TOKEN, 0, BotMessageRecorder.STATUS_FAILED);
            log.warn("语音翻译无结果(语音已发出，字幕缺失): groupId={}", groupId);
            return;
        }
        translation = translation.strip();
        // 翻译调用本身秒级耗时，天然就是语音与字幕的间隔，不再加打字延迟
        Long messageId = oneBotClient.sendGroupMsg(groupId, "[CQ:reply,id=" + voiceMessageId + "]" + translation);
        if (messageId == null) {
            recorder.recordGroupOut(selfId, groupId, LOG_TOKEN + " " + translation, 0, BotMessageRecorder.STATUS_FAILED);
            log.warn("语音翻译发送失败: groupId={}", groupId);
            return;
        }
        store.rememberOwnMessage(groupId, messageId); // 群友回复字幕也能命中 REPLY 触发
        // 刻意不 appendAssistant：上下文只记日语原文，防双语示范带偏语言（见类注释）
        recorder.recordGroupOut(selfId, groupId, LOG_TOKEN + " " + translation, messageId, BotMessageRecorder.STATUS_OK);
        log.info("语音翻译已补发: groupId={}, messageId={}, 译文={}", groupId, messageId, translation);
    }
}
