package com.annosoft.server.bot.sandbox;

import com.annosoft.common.exception.BusinessException;
import com.annosoft.common.result.ErrorCode;
import com.annosoft.onebot.client.OneBotClient;
import com.annosoft.onebot.event.OneBotEvent;
import com.annosoft.server.bot.groupchat.config.GroupChatProperties;
import com.annosoft.server.bot.groupchat.config.GroupChatSettings;
import com.annosoft.server.bot.groupchat.service.BotDecisionOutcome;
import com.annosoft.server.bot.groupchat.service.BotGroupChatService;
import com.annosoft.server.bot.groupchat.service.BotGroupChatStore;
import com.annosoft.server.bot.groupchat.service.BotGroupTrigger;
import com.annosoft.server.bot.groupchat.service.BotProactiveSpeaker;
import com.annosoft.server.bot.persona.persistence.BotGroupProfileEntity;
import com.annosoft.server.bot.persona.service.BotGroupProfileLoader;
import com.annosoft.server.bot.trace.BotDecisionTrace;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/**
 * Bot 沙箱：在网页里模拟一条群消息，复用生产的触发规则 + 系统提示词拼装 + AI 调用 + 标记解析，
 * 但绝不发送真实消息、不写 Redis 上下文/额度、不落库。用于改人格/提示词后即时验证效果。
 */
@Service
@ConditionalOnProperty(prefix = "anno.onebot", name = "enabled", havingValue = "true")
public class BotSandboxService {

    private static final long FALLBACK_SELF_ID = 10000L;
    private static final long SYNTHETIC_SENDER_ID = 900000001L;
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final BotGroupChatService chatService;
    private final BotGroupTrigger trigger;
    private final BotGroupProfileLoader profileLoader;
    private final BotGroupChatStore store;
    private final BotProactiveSpeaker proactiveSpeaker;
    private final GroupChatSettings settings;
    private final ObjectProvider<OneBotClient> oneBotClientProvider;

    private volatile long cachedSelfId;
    private volatile long selfIdFetchedAt;

    public BotSandboxService(BotGroupChatService chatService, BotGroupTrigger trigger,
                             BotGroupProfileLoader profileLoader, BotGroupChatStore store,
                             BotProactiveSpeaker proactiveSpeaker, GroupChatSettings settings,
                             ObjectProvider<OneBotClient> oneBotClientProvider) {
        this.chatService = chatService;
        this.trigger = trigger;
        this.profileLoader = profileLoader;
        this.store = store;
        this.proactiveSpeaker = proactiveSpeaker;
        this.settings = settings;
        this.oneBotClientProvider = oneBotClientProvider;
    }

    public BotSandboxPrefillVO prefill(Long groupId) {
        long gid = groupId == null ? 0L : groupId;
        BotGroupProfileEntity profile = gid > 0 ? profileLoader.loadProfile(gid) : null;
        GroupChatProperties props = settings.current();
        String snapshot = "";
        int memberCount = 0;
        if (gid > 0) {
            try {
                snapshot = store.snapshot(gid, props.contextMaxMessages(), props.contextWindowMinutes());
            } catch (Exception ignored) {
                snapshot = "";
            }
            memberCount = profileLoader.loadMembers(gid).size();
        }
        return new BotSandboxPrefillVO(
                gid,
                profile == null ? null : profile.getGroupName(),
                resolveEffectivePresetKey(profile, null),
                profile == null ? null : profile.getPresetKey(),
                snapshot,
                memberCount,
                props.enabled(),
                props.chatter(),
                props.dryRunGroups().contains(gid),
                props.voiceAllGroups().contains(gid),
                props.wakeWords(),
                resolveSelfId());
    }

    public BotSandboxResultVO simulate(BotSandboxRequest request) {
        if (request == null || request.message() == null || request.message().isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "模拟消息不能为空");
        }
        long started = System.currentTimeMillis();
        long gid = request.groupId() == null ? 0L : request.groupId();
        String senderName = request.senderName() == null || request.senderName().isBlank()
                ? "测试群友" : request.senderName().trim();
        String message = request.message().trim();
        long selfId = resolveSelfId();
        boolean simulateAt = request.simulateAt() == null || request.simulateAt();
        String rawMessage = (simulateAt ? "[CQ:at,qq=" + selfId + "] " : "") + message;
        OneBotEvent.GroupMessage synthetic = new OneBotEvent.GroupMessage(
                Instant.now().getEpochSecond(), selfId, SYNTHETIC_SENDER_ID, gid, 0L, rawMessage,
                new OneBotEvent.Sender(SYNTHETIC_SENDER_ID, senderName, senderName, "member"));

        BotGroupProfileEntity profile = gid > 0 ? profileLoader.loadProfile(gid) : null;
        String effectivePreset = resolveEffectivePresetKey(profile, blankToNull(request.presetKey()));
        Optional<BotGroupTrigger.Result> triggered = trigger.evaluate(synthetic);
        if (triggered.isEmpty()) {
            String detail = settings.current().chatter()
                    ? "未命中 @ / 回复 bot / 唤醒词（闲聊参与开启，但消息无可读文本）"
                    : "未命中 @ / 回复 bot / 唤醒词（闲聊参与关闭）";
            return BotSandboxResultVO.ignored(started, System.currentTimeMillis() - started, detail, effectivePreset);
        }

        BotGroupTrigger.Result triggerResult = triggered.get();
        String triggerDetail = switch (triggerResult.signal()) {
            case AT -> "命中 @ 机器人（模拟）";
            case REPLY -> "回复了 bot 的消息（messageId=" + triggerResult.repliedMessageId() + "）";
            case WAKE_WORD -> "命中唤醒词";
            case CHAT_JOIN -> "闲聊参与（chatter）：普通文本消息进入 AI 判断";
        };

        String contextText = request.context() != null
                ? request.context()
                : (gid > 0 ? safeSnapshot(gid) : "");
        String contextWithCurrent = withCurrentLine(contextText, senderName, message);

        BotGroupChatService.SandboxDecision sd = chatService.sandboxDecision(
                gid, selfId, profile, blankToNull(request.presetKey()), blankToNull(request.systemPromptOverride()),
                triggerResult.signal().description(), contextWithCurrent);
        BotDecisionOutcome outcome = sd.outcome();
        long totalLatency = System.currentTimeMillis() - started;

        if (outcome.isError()) {
            return new BotSandboxResultVO(started, totalLatency, true, triggerResult.signal().name(),
                    triggerResult.signal().description(), triggerDetail, "error", "AI 调用失败",
                    outcome.rawReply(), null, null, outcome.latencyMs(), outcome.usage(), outcome.error(),
                    effectivePreset, sd.systemPrompt(), sd.userPrompt());
        }
        if (outcome.isSilent()) {
            return new BotSandboxResultVO(started, totalLatency, true, triggerResult.signal().name(),
                    triggerResult.signal().description(), triggerDetail, "silent", "哨兵沉默",
                    outcome.rawReply(), null, null, outcome.latencyMs(), outcome.usage(), null,
                    effectivePreset, sd.systemPrompt(), sd.userPrompt());
        }
        BotGroupChatService.ReplyAnalysis analysis = chatService.analyzeReply(gid, outcome.reply());
        boolean emptyText = analysis.text() == null || analysis.text().isBlank();
        return new BotSandboxResultVO(
                started,
                totalLatency,
                true,
                triggerResult.signal().name(),
                triggerResult.signal().description(),
                triggerDetail,
                emptyText ? "silent" : "replied",
                emptyText ? "剥离标记后沉默" : "模拟回复",
                outcome.rawReply(),
                emptyText ? "" : analysis.text(),
                analysis.markers(),
                outcome.latencyMs(),
                outcome.usage(),
                null,
                effectivePreset,
                sd.systemPrompt(),
                sd.userPrompt());
    }

    private String safeSnapshot(long groupId) {
        try {
            GroupChatProperties props = settings.current();
            return store.snapshot(groupId, props.contextMaxMessages(), props.contextWindowMinutes());
        } catch (Exception e) {
            return "";
        }
    }

    private static String withCurrentLine(String context, String senderName, String message) {
        String line = "[" + LocalTime.now().format(HH_MM) + "] " + senderName + ": " + message;
        if (context == null || context.isBlank()) {
            return line;
        }
        return context.stripTrailing() + "\n" + line;
    }

    private String resolveEffectivePresetKey(BotGroupProfileEntity profile, String presetKeyOverride) {
        if (presetKeyOverride != null && !presetKeyOverride.isBlank()) {
            return presetKeyOverride.trim();
        }
        if (profile != null && profile.getPresetKey() != null && !profile.getPresetKey().isBlank()) {
            return profile.getPresetKey();
        }
        return settings.current().presetKey();
    }

    private long resolveSelfId() {
        long fromSpeaker = proactiveSpeaker.selfId();
        if (fromSpeaker > 0) {
            return fromSpeaker;
        }
        long now = System.currentTimeMillis();
        if (cachedSelfId > 0 && now - selfIdFetchedAt < 60_000) {
            return cachedSelfId;
        }
        OneBotClient client = oneBotClientProvider.getIfAvailable();
        if (client != null) {
            Long id = client.getLoginInfo();
            selfIdFetchedAt = now;
            if (id != null && id > 0) {
                cachedSelfId = id;
                return id;
            }
        }
        // 协议端离线兜底占位：只要合成事件的 selfId 与 CQ:at 里的 qq 一致，@ 触发仍可命中
        return FALLBACK_SELF_ID;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
