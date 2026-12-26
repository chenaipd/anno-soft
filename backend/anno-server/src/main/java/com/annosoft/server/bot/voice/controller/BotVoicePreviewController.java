package com.annosoft.server.bot.voice.controller;

import com.annosoft.common.exception.BusinessException;
import com.annosoft.common.result.ErrorCode;
import com.annosoft.common.result.R;
import com.annosoft.server.bot.voice.config.BotVoiceProperties;
import com.annosoft.server.bot.voice.config.BotVoiceSettings;
import com.annosoft.server.bot.voice.service.BotVoiceSpeaker;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * 语音试听台接口：展示当前 TTS 配置/可用情绪，并支持输入文本直接走生产合成链路
 * （与 bot 语音回复同一条 BotVoiceSpeaker.synthesize：清洗、语言判定、情绪切换、失败降级）。
 * 只合成返回音频，不发送 QQ 消息、不落库。
 */
@RestController
@RequestMapping("/api/bot/voice")
public class BotVoicePreviewController {

    private static final int MAX_PREVIEW_TEXT_LENGTH = 500;

    private final ObjectProvider<BotVoiceSpeaker> speakerProvider;
    private final BotVoiceSettings settings;

    public BotVoicePreviewController(ObjectProvider<BotVoiceSpeaker> speakerProvider,
                                     BotVoiceSettings settings) {
        this.speakerProvider = speakerProvider;
        this.settings = settings;
    }

    public record EmotionOption(String key, String label) {
    }

    public record VoiceOptions(
            boolean available,
            String provider,
            String character,
            String mediaType,
            int maxChars,
            boolean translateEnabled,
            String baseUrl,
            List<EmotionOption> emotions) {
    }

    public record VoicePreviewRequest(String text, String emotion) {
    }

    public record VoicePreview(
            String audioBase64,
            String mimeType,
            long byteSize,
            String provider,
            String character,
            String emotion,
            String lang,
            long latencyMs,
            boolean truncated,
            String cleanedNote) {
    }

    @GetMapping("/preview/options")
    public R<VoiceOptions> options() {
        BotVoiceProperties props = settings.current();
        BotVoiceSpeaker speaker = speakerProvider.getIfAvailable();
        boolean available = speaker != null && props.enabled();
        List<EmotionOption> emotions = new ArrayList<>();
        if (available) {
            for (Map.Entry<String, String> entry : speaker.emotionOptions().entrySet()) {
                emotions.add(new EmotionOption(entry.getKey(), entry.getValue()));
            }
        }
        return R.ok(new VoiceOptions(
                available,
                props.provider(),
                props.character(),
                props.mediaType(),
                props.maxChars(),
                props.translateEnabled(),
                props.baseUrl(),
                emotions));
    }

    @PostMapping("/preview")
    public R<VoicePreview> preview(@RequestBody VoicePreviewRequest request) {
        if (request == null || request.text() == null || request.text().isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请输入要合成的文本");
        }
        String text = request.text().trim();
        if (text.length() > MAX_PREVIEW_TEXT_LENGTH) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "试听文本请控制在 " + MAX_PREVIEW_TEXT_LENGTH + " 字以内");
        }
        BotVoiceSpeaker speaker = speakerProvider.getIfAvailable();
        BotVoiceProperties props = settings.current();
        if (speaker == null || !props.enabled()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "语音模块未开启（anno.voice.enabled=false）");
        }
        String emotion = request.emotion() == null || request.emotion().isBlank() ? null : request.emotion().trim();
        long started = System.currentTimeMillis();
        byte[] audio = speaker.synthesize(text, emotion);
        long latency = System.currentTimeMillis() - started;
        if (audio == null || audio.length == 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "语音合成失败：请确认 GPT-SoVITS 服务在线、参考音频已配置并查看后端日志");
        }
        String lang = BotVoiceSpeaker.hasJapanese(text) ? "ja" : "zh";
        boolean truncated = text.length() > props.maxChars();
        return R.ok(new VoicePreview(
                Base64.getEncoder().encodeToString(audio),
                sniffMime(audio),
                audio.length,
                props.provider(),
                props.character(),
                emotion,
                lang,
                latency,
                truncated,
                truncated ? "已按朗读上限 " + props.maxChars() + " 字截断（超长在句末标点处收尾）" : null));
    }

    private static String sniffMime(byte[] bytes) {
        if (bytes.length >= 4 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F') {
            return "audio/wav";
        }
        if (bytes.length >= 3 && bytes[0] == 'I' && bytes[1] == 'D' && bytes[2] == '3') {
            return "audio/mpeg";
        }
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xE0) == 0xE0) {
            return "audio/mpeg";
        }
        return "audio/wav";
    }
}
