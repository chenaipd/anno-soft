package com.annosoft.server.bot.groupchat.service;

import com.annosoft.server.bot.BotTypingPauser;
import com.annosoft.onebot.client.OneBotClient;
import com.annosoft.onebot.event.OneBotEvent;
import com.annosoft.server.bot.groupchat.config.GroupChatSettings;
import com.annosoft.server.bot.persona.persistence.BotGroupMemberEntity;
import com.annosoft.server.bot.persona.persistence.BotGroupProfileEntity;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.annosoft.server.bot.chat.BotForwardReader;
import com.annosoft.server.bot.imagegen.service.BotImageGenService;
import com.annosoft.server.bot.music.service.BotMusicShareService;
import com.annosoft.server.bot.persona.service.BotAiPresetLoader;
import com.annosoft.server.bot.persona.service.BotGroupMemberSync;
import com.annosoft.server.bot.persona.service.BotGroupProfileLoader;
import com.annosoft.server.bot.record.service.BotMessageRecorder;
import com.annosoft.server.bot.sing.service.BotSingService;
import com.annosoft.server.bot.sticker.service.BotStickerLibrary;
import com.annosoft.server.bot.tool.BotKnowledgeTool;
import com.annosoft.server.bot.tool.BotSearchMemory;
import com.annosoft.server.bot.tool.BotWebSearchTool;
import com.annosoft.server.bot.trace.BotDecisionTrace;
import com.annosoft.server.bot.vision.service.BotVisionDescriber;
import com.annosoft.server.bot.voice.service.BotVoiceSpeaker;
import com.annosoft.server.bot.voice.service.BotVoiceTranslator;

/**
 * 群聊对话编排（三层漏斗）：规则触发过滤（{@link BotGroupTrigger}，零 token，只放行
 *
 * @ / 回复 bot / 唤醒词）→ 自保闸门（{@link BotGroupGate}，先拦再调 AI，不为发不出的
 * 回复烧 token）→ AI 一段式决策（NO_REPLY 哨兵，让模型自己判断「点名了但没必要接」）。
 * <p>
 * 活人感来源：上下文是「最近 X 分钟 + 最多 N 条」的群聊流水（含 bot 自己的发言），
 * 时间衰减 + 非逐条应答 + 人格预设可按群切换（群档案 preset_key → bot_ai_preset）。
 * 发言成功才向闸门记账（分钟限流/日配额/冷却），NO_REPLY 与拦截均不消耗配额。
 */
@Slf4j
@Service
@ConditionalOnProperty(prefix = "anno.onebot", name = "enabled", havingValue = "true")
public class BotGroupChatService {

    /**
     * 内置默认群聊人格（兜底）：bot_ai_preset 有 preset_key 对应的启用预设时以库为准
     */
    private static final String DEFAULT_GROUP_PROMPT = """
            你是 QQ 群里的一名普通群成员，说话要像真人：简短、口语化、像插话而不是发言稿。
            
            行为准则：
            1. 不是每次被点名都要接话——废话、纯表情、你提供不了价值的消息，宁可沉默；
            2. 判断不值得回应时，只输出 NO_REPLY（独占一行，不要任何解释）；
            3. 回复保持一两句话（不超过 60 字），禁止 markdown 排版；
            4. 你是平等的群成员，不是客服：可以调侃、反问、婉拒，不必有求必应；
            5. 永远不要自称 AI、模型或机器人；
            6. 想配个表情包时，在回复最后单独输出一行 [STICKER]（系统会从你的表情库随机
               补发一张动画表情）；这是点缀不是标配，大部分回复不需要
            """;

    /**
     * 上下文里的当前时间：带年份/日期/星期——模型不知道今天几号更不知道哪年，实时问题组词
     * 需要年份锚点（实测「S赛 决赛 时间」这类不带年份的问题，没年份推不出本届是 S16）
     */
    private static final DateTimeFormatter NOW_CN = DateTimeFormatter.ofPattern("yyyy年M月d日 E HH:mm", Locale.CHINA);

    /**
     * 主动说话模式的触发描述（没有具体触发事件：定时醒来看到群在聊，插不插话由模型自决）
     */
    private static final String PROACTIVE_TRIGGER = "没有人叫你，你看到群里正在聊，想活跃气氛可以主动插一句";

    private final ChatClient chatClient;
    private final OneBotClient oneBotClient;
    private final BotGroupChatStore store;
    private final BotGroupTrigger trigger;
    private final BotGroupGate gate;
    private final BotChatterThrottle chatterThrottle;
    private final BotGroupProfileLoader profileLoader;
    private final BotGroupMemberSync memberSync;
    private final BotAiPresetLoader presetLoader;
    private final BotMessageRecorder recorder;
    private final BotForwardReader forwardReader;
    private final BotStickerLibrary stickerLibrary;
    private final BotVoiceSpeaker voiceSpeaker;
    private final BotVoiceTranslator voiceTranslator;
    private final BotWebSearchTool webSearchTool;
    private final BotSearchMemory searchMemory;
    private final BotKnowledgeTool knowledgeTool;
    private final BotVisionDescriber visionDescriber;
    private final BotImageGenService imageGen;
    private final BotMusicShareService musicShare;
    private final BotSingService sing;
    private final GroupChatSettings settings;
    private final BotGroupDecisionTracer tracer;

    public BotGroupChatService(ChatClient.Builder chatClientBuilder, OneBotClient oneBotClient,
                               BotGroupChatStore store, BotGroupTrigger trigger, BotGroupGate gate,
                               BotChatterThrottle chatterThrottle,
                               BotGroupProfileLoader profileLoader, BotGroupMemberSync memberSync,
                               BotAiPresetLoader presetLoader, BotMessageRecorder recorder,
                               BotForwardReader forwardReader, BotStickerLibrary stickerLibrary,
                               ObjectProvider<BotVoiceSpeaker> voiceSpeaker,
                               ObjectProvider<BotVoiceTranslator> voiceTranslator,
                               ObjectProvider<BotWebSearchTool> webSearchTool,
                               ObjectProvider<BotSearchMemory> searchMemory,
                               ObjectProvider<BotKnowledgeTool> knowledgeTool,
                               ObjectProvider<BotVisionDescriber> visionDescriber,
                               ObjectProvider<BotImageGenService> imageGen,
                               ObjectProvider<BotMusicShareService> musicShare,
                               ObjectProvider<BotSingService> sing, GroupChatSettings settings,
                               BotGroupDecisionTracer tracer) {
        this.chatClient = chatClientBuilder.build();
        this.oneBotClient = oneBotClient;
        this.store = store;
        this.trigger = trigger;
        this.gate = gate;
        this.chatterThrottle = chatterThrottle;
        this.profileLoader = profileLoader;
        this.memberSync = memberSync;
        this.presetLoader = presetLoader;
        this.recorder = recorder;
        this.forwardReader = forwardReader;
        this.stickerLibrary = stickerLibrary;
        this.voiceSpeaker = voiceSpeaker.getIfAvailable(); // voice 关闭时为 null，回复全部走纯文字
        this.voiceTranslator = voiceTranslator.getIfAvailable(); // 字幕关闭时为 null，语音行为与从前一致
        this.webSearchTool = webSearchTool.getIfAvailable(); // websearch 模块关闭时为 null，AI 链路退回无工具
        this.searchMemory = searchMemory.getIfAvailable(); // 与 webSearchTool 同生灭，关闭时 null
        this.knowledgeTool = knowledgeTool.getIfAvailable(); // rag 模块关闭时为 null，AI 链路无知识检索工具
        this.visionDescriber = visionDescriber.getIfAvailable(); // vision 关闭时为 null，上下文图片退 [图片] 占位
        this.imageGen = imageGen.getIfAvailable(); // 画图关闭时为 null，提示词不出现 [DRAW]，行为与从前一致
        this.musicShare = musicShare.getIfAvailable(); // 音乐分享关闭时为 null，提示词不出现 [MUSIC]，行为与从前一致
        this.sing = sing.getIfAvailable(); // 点唱关闭/未配置时为 null，提示词不出现 [SING]，行为与从前一致
        this.settings = settings;
        this.tracer = tracer;
    }

    public void handle(OneBotEvent.GroupMessage event) {
        if (event.userId() == event.selfId()) {
            return; // 自己消息的回声（发出时已按 out 落库），避免重复记录与自问自答
        }
        // 合并转发占位码 → 拉取真实内容（落库/上下文共用可读文本；无转发的消息零开销）
        String readable = forwardReader.resolve(event.rawMessage());
        boolean dryRun = settings.current().dryRunGroups().contains(event.groupId());
        if (dryRun) {
            // 调试群观测入口：每条消息都可见（正式群不打，防高频刷屏）
            log.info("[dry-run] 收到群消息: groupId={}, userId={}, sender={}, text={}",
                    event.groupId(), event.userId(), event.sender().displayName(), abbreviate(readable));
        }
        Long logId = recorder.recordGroupIn(event, readable);
        stickerLibrary.collect(readable, "group", event.groupId()); // 表情库与群聊开关无关，收消息即积累
        memberSync.sync(event); // 成员自动建档与群聊开关无关，关闭对话也攒「认识谁」的数据
        if (!settings.current().enabled()) {
            log.info("群消息(只记录): groupId={}, userId={}, text={}",
                    event.groupId(), event.userId(), abbreviate(readable));
            tracer.disabled(event, readable, logId, dryRun);
            return;
        }
        store.appendMember(event, readable);
        if (visionDescriber != null) {
            visionDescriber.observe(readable); // 图片异步转述，上下文渲染时才有描述可带
        }
        Optional<BotGroupTrigger.Result> triggered = trigger.evaluate(event);
        if (triggered.isEmpty()) {
            tracer.ignored(event, readable, logId, dryRun); // 普通灌水：已进上下文和落库，零 token；不打日志（高频）
            return;
        }
        BotGroupTrigger.Result triggerResult = triggered.get();
        log.info("群聊触发: groupId={}, userId={}, trigger={}, text={}",
                event.groupId(), event.userId(), triggerResult.signal(), abbreviate(readable));
        BotGroupGate.GateResult gateResult = gate.evaluate(event.groupId());
        if (!gateResult.passed()) {
            tracer.gateBlocked(event, readable, logId, dryRun, triggerResult, gateResult);
            return; // 拦截原因已由闸门打日志（只读检查，先于闲聊节流，避免白占决策窗口）
        }
        // 闲聊插话节流（仅 CHAT_JOIN）：对话流动门槛 + 决策窗口概率，避免「问一句答一句」；
        // 点名（@ / 回复 bot / 唤醒词）不走本闸，必答体验不受影响；dry-run 群跳过便于连续观察
        BotChatterThrottle.ThrottleResult throttleResult;
        if (triggerResult.signal() == BotGroupTrigger.Signal.CHAT_JOIN) {
            if (!dryRun) {
                throttleResult = chatterThrottle.evaluate(event.groupId(),
                        store.flowSinceLastAssistant(event.groupId(), settings.current().contextWindowMinutes()));
                if (!throttleResult.passed()) {
                    tracer.throttleBlocked(event, readable, logId, dryRun, triggerResult, gateResult, throttleResult);
                    return; // 拦截原因已由节流器打日志；消息已进上下文与落库，零 token
                }
            } else {
                throttleResult = BotChatterThrottle.ThrottleResult.skipped("调试群（dry-run）跳过闲聊节流");
            }
        } else {
            throttleResult = BotChatterThrottle.ThrottleResult.skipped("点名触发（@ / 回复 / 唤醒词）不走闲聊节流");
        }
        BotGroupProfileEntity profile = profileLoader.loadProfile(event.groupId());
        BotDecisionOutcome decision = decide(event.groupId(), event.selfId(), profile,
                triggerResult.signal().description(),
                store.snapshot(event.groupId(), settings.current().contextMaxMessages(), settings.current().contextWindowMinutes()));
        String groupName = profile == null ? null : profile.getGroupName();
        if (!decision.isReply()) {
            if (decision.isSilent()) {
                log.info("群聊 AI 决策不回应: groupId={}, trigger={}", event.groupId(), triggerResult.signal());
            }
            tracer.finished(event, readable, logId, dryRun, groupName, triggerResult, gateResult, throttleResult,
                    decision, null);
            return;
        }
        BotDeliveryResult delivery = deliverReply(event.groupId(), event.selfId(), decision.reply(), "群聊",
                triggerResult.signal().name(), dryRun, null);
        tracer.finished(event, readable, logId, dryRun, groupName, triggerResult, gateResult, throttleResult,
                decision, delivery);
    }

    record ParsedReply(BotVoiceSpeaker.VoiceWithText voice, BotDecisionTrace.ReplyMarkers markers,
                       BotImageGenService.ReplyWithDraw draw, BotMusicShareService.ReplyWithMusic music,
                       BotSingService.ReplyWithSing sing, BotStickerLibrary.ReplyWithSticker sticker,
                       boolean wantsVoice) {
    }

    /**
     * 回复标记拆解（[DRAW]/[MUSIC]/[SING]/[STICKER]/[VOICE:情绪] 依次剥离）：生产发送出口与沙箱共用，
     * 保证沙箱解析结果与真实发送完全一致
     */
    private ParsedReply parseReply(long groupId, String reply) {
        BotImageGenService.ReplyWithDraw draw = imageGen == null
                ? new BotImageGenService.ReplyWithDraw(reply, null)
                : imageGen.split(reply); // [DRAW] 先剥（描述不能进 TTS 朗读/表情选取）
        BotMusicShareService.ReplyWithMusic music = musicShare == null
                ? new BotMusicShareService.ReplyWithMusic(draw.text(), null)
                : musicShare.split(draw.text()); // [MUSIC] 次剥（歌名同样不能进 TTS/表情选取）
        BotSingService.ReplyWithSing singReply = sing == null
                ? new BotSingService.ReplyWithSing(music.text(), null, null)
                : sing.split(music.text()); // [SING] 在 [MUSIC] 后剥（歌名同样不能进 TTS/表情选取）
        BotStickerLibrary.ReplyWithSticker split = stickerLibrary.split(singReply.text());
        BotVoiceSpeaker.VoiceWithText voice = voiceSpeaker == null
                ? new BotVoiceSpeaker.VoiceWithText(split.text(), false, null)
                : voiceSpeaker.split(split.text());
        // 语音全开群：AI 漏写 [VOICE:情绪] 标记也强制走语音（情绪缺省由提供方回退默认），保证每条都是语音
        boolean voiceAll = voiceSpeaker != null && settings.current().voiceAllGroups().contains(groupId);
        boolean wantsVoice = voice.voice() || voiceAll;
        BotDecisionTrace.ReplyMarkers markers = new BotDecisionTrace.ReplyMarkers(
                wantsVoice, voice.emotion(), split.sticker() != null, draw.prompt(), music.query(),
                singMarkerText(singReply));
        return new ParsedReply(voice, markers, draw, music, singReply, split, wantsVoice);
    }

    /**
     * 决策追踪里的点唱标记展示：AI 指定了时长时带上（如「歌名 歌手|15s」）
     */
    private static String singMarkerText(BotSingService.ReplyWithSing singReply) {
        if (singReply.query() == null) {
            return null;
        }
        return singReply.durationSec() == null
                ? singReply.query() : singReply.query() + "|" + singReply.durationSec() + "s";
    }

    /**
     * 沙箱用：解析回复最终正文与标记，不发送、不落库
     */
    public record ReplyAnalysis(String text, BotDecisionTrace.ReplyMarkers markers) {
    }

    public ReplyAnalysis analyzeReply(long groupId, String reply) {
        ParsedReply parsed = parseReply(groupId, reply);
        return new ReplyAnalysis(parsed.voice().text(), parsed.markers());
    }

    /**
     * 决策产出回复后的统一发送出口（被动回复与主动说话共用，语音/表情/画图能力都挂在这里）：
     * 剥 [DRAW]/[STICKER]/[VOICE] 标记 → dry-run 分支（只打日志/落库）→ 语音分支（TTS 成功发 record，
     * 合成或发送失败降级文字）→ 文字发送 → 闸门记账/上下文/own-message/落库 → 表情/画图/字幕补发。
     * 正文剥完为空视为 AI 决策沉默（表情/语音/画图不单独成句）。
     *
     * @param scene     日志场景前缀（「群聊」/「主动说话」）
     * @param trigger   触发信号名（主动说话传 null，日志省略 trigger 段）
     * @param afterSent 发送成功后的回调（主动说话记间隔用；无附加动作为 null）
     */
    BotDeliveryResult deliverReply(long groupId, long selfId, String reply, String scene, String trigger,
                                   boolean dryRun, Runnable afterSent) {
        ParsedReply parsed = parseReply(groupId, reply);
        String triggerPart = trigger == null ? "" : ", trigger=" + trigger;
        BotImageGenService.ReplyWithDraw draw = parsed.draw();
        BotMusicShareService.ReplyWithMusic music = parsed.music();
        BotSingService.ReplyWithSing singReply = parsed.sing();
        BotStickerLibrary.ReplyWithSticker split = parsed.sticker();
        BotVoiceSpeaker.VoiceWithText voice = parsed.voice();
        boolean wantsVoice = parsed.wantsVoice();
        BotDecisionTrace.ReplyMarkers markers = parsed.markers();
        if (voice.text().isBlank()) {
            log.info("{} AI 决策不回应: groupId={}{}", scene, groupId, triggerPart);
            return new BotDeliveryResult(BotDeliveryResult.KIND_EMPTY, "", markers, null);
        }
        // 情绪标记服从度观测（2026-11-16 首测即漏标一次：「你的师傅呢」该用低落悲伤却静默回退日常平静音色）。
        // 原始回复任何日志都不落，无法分辨「没写标记」与「写了但格式解析不了」（如全角括号）——这里把原文打 warn；
        // emotionOptions 为空时提示词本就不要求标记，不告警；非语音全开群的裸 [VOICE] 同属漏情绪，一并覆盖
        if (voice.emotion() == null && voiceSpeaker != null && !voiceSpeaker.emotionOptions().isEmpty()
                && wantsVoice) {
            log.warn("{}语音回复未带 [VOICE:情绪] 标记（原文={}）: groupId={}{}",
                    scene, abbreviate(reply), groupId, triggerPart);
        }
        if (dryRun) {
            // 调试群：回复只打日志不发送（语音连 TTS 都不调，观察决策即可）；上下文照常，闸门不计数不冷却
            store.appendAssistant(groupId, voice.text());
            recorder.recordGroupOut(selfId, groupId,
                    wantsVoice ? BotVoiceSpeaker.logContent(voice.text(), voice.emotion()) : voice.text(),
                    0, BotMessageRecorder.STATUS_DRY_RUN);
            log.info("[dry-run] {}回复未发送: groupId={}{}, 答={}", scene, groupId, triggerPart, abbreviate(voice.text()));
            sendCompanions(groupId, selfId, split, draw, music, singReply, true);
            if (voiceTranslator != null && wantsVoice) {
                voiceTranslator.sendCompanion(groupId, selfId, voice.text(), 0, true);
            }
            return new BotDeliveryResult(BotDeliveryResult.KIND_DRY_RUN, voice.text(), markers, null);
        }
        if (wantsVoice) {
            byte[] audio = voiceSpeaker.synthesize(voice.text(), voice.emotion());
            if (audio != null) {
                BotTypingPauser.beforeText(voice.text()); // 录一条语音也要时间（dry-run 分支不延迟）
                Long messageId = oneBotClient.sendGroupMsg(groupId, voiceSpeaker.sendCq(audio));
                if (messageId != null) {
                    gate.recordReply(groupId);
                    store.appendAssistant(groupId, voice.text()); // 上下文记说的话（文字内容），bot 知道自己「说过」什么
                    store.rememberOwnMessage(groupId, messageId);
                    if (afterSent != null) {
                        afterSent.run();
                    }
                    recorder.recordGroupOut(selfId, groupId, BotVoiceSpeaker.logContent(voice.text(), voice.emotion()),
                            messageId, BotMessageRecorder.STATUS_OK);
                    log.info("{}语音已发送: groupId={}, emotion={}, 答={}",
                            scene, groupId, voice.emotion(), abbreviate(voice.text()));
                    sendCompanions(groupId, selfId, split, draw, music, singReply, false);
                    if (voiceTranslator != null) {
                        voiceTranslator.sendCompanion(groupId, selfId, voice.text(), messageId, false);
                    }
                    return new BotDeliveryResult(BotDeliveryResult.KIND_SENT, voice.text(), markers, messageId);
                }
                recorder.recordGroupOut(selfId, groupId, BotVoiceSpeaker.logContent(voice.text(), voice.emotion()),
                        0, BotMessageRecorder.STATUS_FAILED);
                log.warn("{}语音发送失败，降级文字重发: groupId={}", scene, groupId);
            } else {
                log.warn("{}语音合成失败，降级文字回复: groupId={}", scene, groupId);
            }
        }
        BotTypingPauser.beforeText(voice.text()); // 模拟打字节奏，太快的回复一眼假
        Long messageId = oneBotClient.sendGroupMsg(groupId, voice.text());
        if (messageId == null) {
            recorder.recordGroupOut(selfId, groupId, voice.text(), 0, BotMessageRecorder.STATUS_FAILED);
            return new BotDeliveryResult(BotDeliveryResult.KIND_FAILED, voice.text(), markers, null);
        }
        gate.recordReply(groupId);
        store.appendAssistant(groupId, voice.text());
        store.rememberOwnMessage(groupId, messageId);
        if (afterSent != null) {
            afterSent.run();
        }
        recorder.recordGroupOut(selfId, groupId, voice.text(), messageId, BotMessageRecorder.STATUS_OK);
        log.info("{}已回复: groupId={}{}, 答={}", scene, groupId, triggerPart, abbreviate(voice.text()));
        sendCompanions(groupId, selfId, split, draw, music, singReply, false);
        return new BotDeliveryResult(BotDeliveryResult.KIND_SENT, voice.text(), markers, messageId);
    }

    private void sendCompanions(long groupId, long selfId, BotStickerLibrary.ReplyWithSticker split,
                                BotImageGenService.ReplyWithDraw draw, BotMusicShareService.ReplyWithMusic music,
                                BotSingService.ReplyWithSing singReply, boolean dryRun) {
        if (split.sticker() != null) {
            stickerLibrary.sendCompanion(groupId, selfId, split.sticker(), dryRun);
        }
        if (draw.prompt() != null) {
            imageGen.sendCompanion(groupId, selfId, draw.prompt(), dryRun);
        }
        if (music.query() != null) {
            musicShare.sendCompanion(groupId, selfId, music.query(), dryRun);
        }
        if (singReply.query() != null) {
            sing.sendCompanion(groupId, selfId, singReply.query(), singReply.durationSec(), dryRun);
        }
    }

    /**
     * 主动说话决策入口（{@link BotProactiveSpeaker} 定时唤醒、过完条件闸后调用）：
     * 知识组装（人格/群档案/成员名册）与 AI 一段式决策与被动链路完全共用
     */
    public BotDecisionOutcome proactiveDecision(long groupId, long selfId) {
        BotGroupProfileEntity profile = profileLoader.loadProfile(groupId);
        String snapshot = store.snapshot(groupId, settings.current().contextMaxMessages(), settings.current().contextWindowMinutes());
        return decide(groupId, selfId, profile, PROACTIVE_TRIGGER, snapshot);
    }

    /**
     * 沙箱决策：与生产链路共用系统提示词拼装 + AI 调用 + NO_REPLY 判定，可覆盖人格/系统提示词、
     * 使用自定义上下文，且不读写会话搜索记忆；返回实际下发的提示词供前端审阅
     */
    public record SandboxDecision(String systemPrompt, String userPrompt, BotDecisionOutcome outcome) {
    }

    public SandboxDecision sandboxDecision(long groupId, long selfId, BotGroupProfileEntity profile,
                                           String presetKeyOverride, String systemPromptOverride,
                                           String triggerDescription, String snapshot) {
        String system = assembleSystem(groupId, selfId, profile, presetKeyOverride, systemPromptOverride);
        String user = buildUserPrompt(triggerDescription, snapshot);
        BotDecisionOutcome outcome = callModel(groupId, system, user, false);
        return new SandboxDecision(system, user, outcome);
    }

    /**
     * 群聊 AI 一段式决策（秒级阻塞 IO，事件分发线程是虚拟线程）。
     * 人格走 bot_ai_preset（群档案可按群覆盖 preset_key），群档案拼进系统提示词；
     * websearch 模块开启时挂联网搜索工具，模型遇到实时问题自主调用后再组织回复；
     * 输出用 maxTokens 限制短回复自保；NO_REPLY 哨兵视为「决定沉默」
     */
    private BotDecisionOutcome decide(long groupId, long selfId, BotGroupProfileEntity profile,
                                      String triggerDescription, String snapshot) {
        String system = assembleSystem(groupId, selfId, profile, null, null);
        String user = buildUserPrompt(triggerDescription, snapshot);
        return callModel(groupId, system, user, true);
    }

    private String buildUserPrompt(String triggerDescription, String snapshot) {
        return """
                【最近的群聊】
                %s
                【本次触发】%s
                【当前时间】%s
                
                想接话就给出回复内容，没什么可说就只输出 NO_REPLY。
                """.formatted(snapshot.isBlank() ? "（最近没有其他发言）" : snapshot,
                triggerDescription, NOW_CN.format(LocalDateTime.now()));
    }

    /**
     * 单次 AI 调用：挂工具（websearch / knowledge）、限输出 token、NO_REPLY 哨兵判定、统计耗时与用量。
     * useSearchMemory=false（沙箱）时不读写会话搜索记忆，避免污染真实群的搜索资料
     */
    private BotDecisionOutcome callModel(long groupId, String system, String user, boolean useSearchMemory) {
        long start = System.currentTimeMillis();
        boolean memoryActive = useSearchMemory && searchMemory != null;
        if (memoryActive) {
            searchMemory.begin("g", groupId);
        }
        try {
            String finalSystem = system;
            if (memoryActive) {
                String recalled = searchMemory.recall();
                if (!recalled.isBlank()) {
                    finalSystem += "\n\n【你最近查到的资料】\n" + recalled;
                }
            }
            ChatClient.ChatClientRequestSpec spec = chatClient.prompt()
                    .system(finalSystem)
                    .user(user)
                    .options(ChatOptions.builder().maxTokens(settings.current().maxOutputTokens()));
            if (webSearchTool != null) {
                spec = spec.tools(webSearchTool);
            }
            if (knowledgeTool != null) {
                spec = spec.tools(knowledgeTool);
            }
            ChatClient.CallResponseSpec callResponse = spec.call();
            String reply = callResponse.content();
            long latency = System.currentTimeMillis() - start;
            ChatResponse chatResponse = callResponse.chatResponse();
            BotDecisionTrace.Usage usage = extractUsage(chatResponse);
            if (reply == null) {
                return new BotDecisionOutcome(BotDecisionOutcome.STATUS_SILENT, null, null, latency, usage, null);
            }
            warnIfTruncated(groupId, chatResponse, reply);
            String normalized = reply.replace(" ", "").replace("\n", "").toUpperCase(Locale.ROOT);
            if (normalized.startsWith("NO_REPLY")) {
                return new BotDecisionOutcome(BotDecisionOutcome.STATUS_SILENT, reply, null, latency, usage, null);
            }
            return new BotDecisionOutcome(BotDecisionOutcome.STATUS_REPLY, reply, reply.trim(), latency, usage, null);
        } catch (Exception e) {
            log.error("群聊 AI 决策失败: groupId={}", groupId, e);
            String brief = e.getMessage() == null || e.getMessage().isBlank()
                    ? e.getClass().getSimpleName() : e.getMessage();
            return new BotDecisionOutcome(BotDecisionOutcome.STATUS_ERROR, null, null,
                    System.currentTimeMillis() - start, null, abbreviate(brief));
        } finally {
            if (memoryActive) {
                searchMemory.end();
            }
        }
    }

    private static BotDecisionTrace.Usage extractUsage(ChatResponse chatResponse) {
        try {
            if (chatResponse == null || chatResponse.getMetadata() == null
                    || chatResponse.getMetadata().getUsage() == null) {
                return null;
            }
            var usage = chatResponse.getMetadata().getUsage();
            return new BotDecisionTrace.Usage(usage.getPromptTokens(), usage.getCompletionTokens(),
                    usage.getTotalTokens(), chatResponse.getMetadata().getModel());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * finish_reason=length 说明回复被 maxTokens 掐断（截到上限直接停），告警带已发内容便于发现长回复被腰斩
     */
    private void warnIfTruncated(long groupId, ChatResponse chatResponse, String reply) {
        if (chatResponse == null) {
            return;
        }
        for (Generation generation : chatResponse.getResults()) {
            String finishReason = generation.getMetadata().getFinishReason();
            if ("length".equalsIgnoreCase(finishReason)) {
                log.warn("群聊 AI 回复被 maxTokens={} 截断: groupId={}, 已发内容={}",
                        settings.current().maxOutputTokens(), groupId, abbreviate(reply));
                return;
            }
        }
    }

    /**
     * 人格预设 + 群档案知识 + 成员名册拼系统提示词；档案未建档时只用预设（默认人格兜底）
     */
    private String assembleSystem(long groupId, long selfId, BotGroupProfileEntity profile,
                                  String presetKeyOverride, String systemPromptOverride) {
        String presetKey = !isBlank(presetKeyOverride) ? presetKeyOverride
                : (profile == null || isBlank(profile.getPresetKey())
                ? settings.current().presetKey() : profile.getPresetKey());
        String basePrompt = !isBlank(systemPromptOverride)
                ? systemPromptOverride
                : presetLoader.loadSystemPrompt(presetKey, DEFAULT_GROUP_PROMPT);
        StringBuilder sb = new StringBuilder(basePrompt);
        if (profile != null) {
            sb.append("\n\n【你所在的群】").append(isBlank(profile.getGroupName()) ? "（未填写）" : profile.getGroupName());
            appendIfPresent(sb, "【成员关系】", profile.getRelations());
            appendIfPresent(sb, "【常见话题】", profile.getTopics());
            appendIfPresent(sb, "【其他备注】", profile.getNotes());
        }
        appendMembers(sb, groupId, selfId);
        // 能力提示由代码拼装而非依赖库里的预设（预设是可替换的人格文本，改库不该丢功能）
        sb.append("\n\n【表情包】想配个表情时，在回复最后单独输出一行 [STICKER]，系统会从表情库随机补发一张；")
                .append("这是点缀不是标配，大部分回复不需要");
        if (imageGen != null && imageGen.isReady()) {
            sb.append("\n\n【画画】群友想看图（「画个 xx」「来一张 xx」类请求）时，在回复最后单独输出一行")
                    .append(" [DRAW:画面描述]，描述写具体些（主体、动作、风格、氛围，30~80 字），")
                    .append("系统会生成图片单独补发；画图是点缀不是标配，且必须配一句话，不能只发图不说话");
        }
        if (musicShare != null) {
            sb.append(BotMusicShareService.MUSIC_HINT);
        }
        if (sing != null && sing.isReady()) {
            sb.append(BotSingService.SING_HINT);
        }
        if (voiceSpeaker != null) {
            Map<String, String> emotionOptions = voiceSpeaker.emotionOptions();
            boolean voiceAll = settings.current().voiceAllGroups().contains(groupId);
            if (voiceAll) {
                // 语音全开群：每条回复都是语音，提示词去掉「点缀」措辞并要求必带情绪标记
                //（模型服从度非 100%，漏写时代码会兜底转语音，情绪走默认）
                if (emotionOptions.isEmpty()) {
                    sb.append("\n\n【语音】你的每一条回复都会转成语音发出，所以内容要写成适合朗读的口语短句：")
                            .append("纯文字、不超过 50 字、不要表情符号/markdown/链接");
                } else {
                    String options = emotionOptions.entrySet().stream()
                            .map(e -> e.getKey() + "(" + e.getValue() + ")")
                            .collect(Collectors.joining("、"));
                    sb.append("\n\n【语音】你的每一条回复都会转成语音发出，因此每条回复的末尾都必须单独输出一行")
                            .append(" [VOICE:情绪]，情绪从这些里选一个贴合本条回复心情的：").append(options)
                            .append("；内容要写成适合朗读的口语短句：纯文字、不超过 50 字、不要表情符号/markdown/链接");
                }
            } else if (emotionOptions.isEmpty()) {
                sb.append("\n\n【语音】想用语音说话时，在回复最后单独输出一行 [VOICE]，这条回复会转成你的声音发出去")
                        .append("（不再显示文字），所以内容要写成适合朗读的口语短句：纯文字、不超过 50 字、")
                        .append("不要表情符号/markdown/链接；这是点缀不是标配，大部分回复仍用文字");
            } else {
                String options = emotionOptions.entrySet().stream()
                        .map(e -> e.getKey() + "(" + e.getValue() + ")")
                        .collect(Collectors.joining("、"));
                sb.append("\n\n【语音】想用语音说话时，在回复最后单独输出一行 [VOICE:情绪]，情绪从这些里选一个贴合")
                        .append("这条回复心情的：").append(options)
                        .append("；整条回复会转成你的声音发出去（不再显示文字），内容要写成适合朗读的口语短句：")
                        .append("纯文字、不超过 50 字、不要表情符号/markdown/链接；这是点缀不是标配，大部分回复仍用文字");
            }
        }
        if (voiceTranslator != null) {
            // 字幕知情告知：模型知道群友能看懂中文翻译，就不会多此一举自己翻译/解释（防提示词层面污染）
            sb.append("\n\n【中文字幕】你用日语发语音后，系统会自动在语音后补发一条中文翻译，群友都能看懂；")
                    .append("你不需要自己翻译或解释意思，保持用日语自然说话即可");
        }
        if (webSearchTool != null) {
            sb.append(BotWebSearchTool.SEARCH_HINT);
        }
        return sb.toString();
    }

    /**
     * 成员名册（bot_group_member）：事件自动建档 + 人工 persona/notes。
     * 跳过 bot 自己（上下文里显示为「你」）；没人建档则整块省略。按 QQ 号排序稳定输出
     */
    private void appendMembers(StringBuilder sb, long groupId, long selfId) {
        if (groupId <= 0) {
            return;
        }
        List<String> lines = profileLoader.loadMembers(groupId).stream()
                .filter(m -> m.getMemberQq() != selfId)
                .map(BotGroupChatService::renderMember)
                .toList();
        if (!lines.isEmpty()) {
            sb.append("\n\n【群成员】\n").append(String.join("\n", lines));
        }
    }

    /**
     * 行格式：- 显示名（群身份）：性格；备注（身份/描述为空自动省略对应部分）
     */
    private static String renderMember(BotGroupMemberEntity m) {
        StringBuilder line = new StringBuilder("- ").append(m.getDisplayName());
        if (!isBlank(m.getRole())) {
            line.append("（").append(m.getRole()).append("）");
        }
        String desc = Stream.of(m.getPersona(), m.getNotes())
                .filter(s -> !isBlank(s))
                .collect(Collectors.joining("；"));
        if (!desc.isEmpty()) {
            line.append("：").append(desc);
        }
        return line.toString();
    }

    private static void appendIfPresent(StringBuilder sb, String title, String content) {
        if (!isBlank(content)) {
            sb.append("\n").append(title).append(content);
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String abbreviate(String text) {
        String oneLine = text.replace('\n', ' ');
        return oneLine.length() <= 50 ? oneLine : oneLine.substring(0, 50) + "...";
    }
}
