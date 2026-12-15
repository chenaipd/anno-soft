package com.annosoft.server.bot.voice.service;

import com.annosoft.server.bot.voice.config.BotVoiceSettings;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Base64;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.annosoft.server.bot.voice.client.EdgeTtsClient;
import com.annosoft.server.bot.voice.client.GptSoVitsTtsClient;

/**
 * 语音回复（朗读清洗 + TTS 路由调度 + record 消息构建，bot 发语音的唯一通道）：
 * <ul>
 *   <li>决策拆分：AI 回复里的 [VOICE] / [VOICE:情绪] 标记 → （纯文本, 是否发语音, 情绪）；
 *       与 [STICKER] 同模式——标记在回复末尾单独一行，由代码拼进能力提示（改库预设不丢功能），
 *       可选情绪列表由提供方暴露（gptsovits 从参考索引读，换角色自动跟随）；</li>
 *   <li>朗读清洗：emoji/markdown/URL 在 TTS 里读不出或读出怪音，合成前剥除；换行折成逗号；
 *       超长在句末标点处截断（max-chars，群聊语音太长没人听完）；清洗后为空不合成；</li>
 *   <li>语言路由：清洗后文本按「是否含日文假名」判定语言（zh/ja——假名是日语的可靠特征，
 *       汉字两语共用不能作为判据）；provider=auto 时 ja → gptsovits（克隆通道）、其余 → edge，
 *       手动模式固定用所配提供方；语言同时作为 text_lang 传给 gptsovits；</li>
 *   <li>失败降级：合成失败/响应异常一律返回 null，调用方降级发文字——回复不丢，TTS 服务不可用
 *       时语音能力整体自然退化成纯文字；</li>
 *   <li>发送形态：base64:// 塞进 record CQ——QQ.app 沙箱读不了项目目录（表情 file:// EPERM 实证），
 *       base64 让 NapCat 从请求体拿字节；音频转 silk 由 NapCat 侧 ffmpeg 完成（本机需装 ffmpeg）。</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "anno.voice", name = "enabled", havingValue = "true")
public class BotVoiceSpeaker {

    /**
     * AI 表达「这条回复用语音说」的标记（回复末尾单独一行，大小写不敏感）：
     * [VOICE] 用默认情绪；[VOICE:情绪] 由 AI 指定情绪（英文 key 或中文标签均可，
     * 中英文冒号都认），提供方匹配不上会回退默认情绪
     */
    private static final Pattern VOICE_MARKER = Pattern.compile("\\[VOICE(?:[:：]([^]]*))?]", Pattern.CASE_INSENSITIVE);

    /**
     * 单条语音字节上限：mp3 48kbps 15s≈90KB、wav 24kHz/16bit 15s≈1.4MB；10MB 只是防异常响应的兜底
     */
    private static final long MAX_AUDIO_BYTES = 10 * 1024 * 1024L;

    /**
     * 句末标点（超长截断时优先在最后出现的标点处切，保句子完整）
     */
    private static final String SENTENCE_END = "。！？!?；;，,";

    private final BotVoiceSettings settings;
    private final BotTtsProvider edge;
    private final BotTtsProvider gptSoVits;

    public BotVoiceSpeaker(BotVoiceSettings settings, EdgeTtsClient edge, GptSoVitsTtsClient gptSoVits) {
        settings.current().validate(); // provider 合法性与所选提供方硬前置启动即校验（配错 provider/缺参考音频都在这里炸）
        this.settings = settings;
        this.edge = edge;
        this.gptSoVits = gptSoVits;
        if ("auto".equals(settings.current().provider())
                && (settings.current().packRoot().isBlank() || settings.current().character().isBlank())) {
            // auto 容忍 gptSoVits 缺配置（不阻断启动），但要让用户知道日语会静默降级文字
            log.warn("anno.voice.provider=auto 但 gptSoVits 分享包未配置（pack-root/character），日文回复将降级为文字");
        }
    }

    /**
     * 拆分结果：text 为剥标记后的纯文本；emotion 为 AI 指定的情绪（未指定为 null）；voice=false 表示发文字
     */
    public record VoiceWithText(String text, boolean voice, String emotion) {
    }

    /**
     * 拆分 AI 回复：剥 [VOICE] / [VOICE:情绪] 标记（可多处）→（纯文本, 是否发语音, 情绪）。
     * 情绪取第一处标记的值；剥完正文为空视为 AI 没想说话（voice=false，调用方按沉默处理——没内容可念）
     */
    public VoiceWithText split(String reply) {
        if (reply == null || !reply.contains("[")) {
            return new VoiceWithText(reply, false, null);
        }
        Matcher matcher = VOICE_MARKER.matcher(reply);
        boolean wants = matcher.find();
        String emotion = wants ? normalizeEmotion(matcher.group(1)) : null;
        String text = wants ? matcher.replaceAll("").strip() : reply;
        return new VoiceWithText(text, wants && !text.isBlank(), emotion);
    }

    private static String normalizeEmotion(String token) {
        if (token == null) {
            return null;
        }
        String trimmed = token.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * 文本合成语音（秒级阻塞 IO，调用方在虚拟线程上）：清洗 → 语言判定/提供方路由 → 合成。
     * 返回音频字节；清洗后为空/调用失败/响应异常返回 null（调用方降级发文字）
     */
    public byte[] synthesize(String text, String emotion) {
        String cleaned = cleanForSpeech(text);
        if (cleaned == null) {
            log.warn("TTS 文本清洗后为空，跳过合成");
            return null;
        }
        String lang = hasJapanese(cleaned) ? "ja" : "zh";
        BotTtsProvider provider = pickProvider(lang);
        if (provider == null) {
            log.warn("TTS 提供方路由落空: provider={}, lang={}", settings.current().provider(), lang);
            return null;
        }
        byte[] bytes = provider.synthesize(cleaned, lang, emotion);
        if (bytes == null) {
            return null; // 失败原因已由提供方打日志
        }
        if (bytes.length == 0 || bytes.length > MAX_AUDIO_BYTES) {
            log.warn("TTS 音频字节数异常: {} bytes", bytes.length);
            return null;
        }
        log.info("TTS 合成完成: provider={}, lang={}, emotion={}, chars={}, bytes={}",
                provider.name(), lang, emotion, cleaned.length(), bytes.length);
        return bytes;
    }

    /**
     * 可选情绪（key → 中文标签），来自 gptsovits 参考索引（edge 为空 Map）——AI 提示词拼装用。
     * AI 输出 [VOICE:情绪] 时提供方按 key/标签双路匹配，匹配不上回退默认情绪
     */
    public Map<String, String> emotionOptions() {
        return gptSoVits.emotions();
    }

    /**
     * 提供方路由：auto 按语言分流（日文假名 → gptsovits 克隆通道，其余 → edge），手动模式固定。
     * default 分支理论不可达（validate 已拦非法值），保险起见返回 null 走文字降级
     */
    private BotTtsProvider pickProvider(String lang) {
        return switch (settings.current().provider()) {
            case "auto" -> "ja".equals(lang) ? gptSoVits : edge;
            case "edge" -> edge;
            case "gptsovits" -> gptSoVits;
            default -> null;
        };
    }

    /**
     * 日文判定：假名占比 ≥ 20% 才算日语。假名是日语独有字符，但 AI 语言漂移时中文回复
     * 偶尔会零星混入「さん」「の」（真日语句子假名占比通常 40%+，助词全是假名）——
     * 仅凭「出现假名」会把漂移的中文误喂给日语模型读出怪音，占比门槛让其回 edge
     * （至少语言正确），日志出现 provider=edge, lang=zh 即为模型漂移信号。
     * 包内共享：{@link BotVoiceTranslator} 用同一判据决定日语语音是否需要中文字幕
     */
    static boolean hasJapanese(String text) {
        long total = text.codePoints().filter(cp -> !Character.isWhitespace(cp)).count();
        if (total == 0) {
            return false;
        }
        long kana = text.codePoints().filter(BotVoiceSpeaker::isKana).count();
        return (double) kana / total >= 0.2;
    }

    /**
     * 假名（平/片/半角片假名，含长音符号）
     */
    private static boolean isKana(int cp) {
        return (cp >= 0x3040 && cp <= 0x30FF)       // 平假名 + 片假名（含长音符号）
                || (cp >= 0x31F0 && cp <= 0x31FF)   // 片假名音标扩展
                || (cp >= 0xFF66 && cp <= 0xFF9F);  // 半角片假名
    }

    /**
     * 发送用 record CQ：base64 形态（NapCat 从请求体拿字节，绕开 QQ.app 沙箱对本地文件的 EPERM）
     */
    public String sendCq(byte[] audio) {
        return "[CQ:record,file=base64://" + Base64.getEncoder().encodeToString(audio) + "]";
    }

    /**
     * 落库/日志用轻量标记（base64 单条 MB 级不能进消息表，表情同约定）；带情绪时形式为 [语音:joy]
     */
    public static String logContent(String spoken, String emotion) {
        String emotionPart = emotion == null || emotion.isBlank() ? "" : ":" + emotion;
        return "[语音" + emotionPart + "]" + spoken;
    }

    /**
     * 朗读清洗：剥 emoji/装饰符号（读不出或读怪音）、markdown 记号、URL、行首列表符；
     * 换行折成逗号（口语停顿）；超长在句末标点处截断并补句号。清洗后无可读文本返回 null
     */
    private String cleanForSpeech(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        text.codePoints().forEach(cp -> {
            if (!isNoiseSymbol(cp)) {
                sb.appendCodePoint(cp);
            }
        });
        String cleaned = sb.toString()
                .replaceAll("https?://\\S+", "")
                .replaceAll("(?m)^[-•]\\s*", "")
                .replaceAll("[*#`_~>|\\[\\]]", "")
                .replaceAll("\\r?\\n+", "，")
                .replaceAll("[ \\t]{2,}", " ")
                .strip();
        cleaned = cleaned.replaceAll("^[，,、\\s]+|[，,、\\s]+$", "");
        if (cleaned.isEmpty()) {
            return null;
        }
        if (cleaned.length() > settings.current().maxChars()) {
            cleaned = truncateAtSentence(cleaned);
        }
        // 句尾标点让语调自然收住，没有则补句号
        char last = cleaned.charAt(cleaned.length() - 1);
        if (SENTENCE_END.indexOf(last) < 0 && last != '…' && last != '～') {
            cleaned = cleaned + "。";
        }
        return cleaned;
    }

    /**
     * 超长截断：优先在 maxChars 内最后一个句末标点处切（句子完整）；整段无标点硬切
     */
    private String truncateAtSentence(String text) {
        String head = text.substring(0, settings.current().maxChars());
        int cut = -1;
        for (int i = head.length() - 1; i >= head.length() / 2; i--) {
            if (SENTENCE_END.indexOf(head.charAt(i)) >= 0) {
                cut = i + 1;
                break;
            }
        }
        return cut > 0 ? head.substring(0, cut) : head;
    }

    /**
     * 朗读噪音符号判定：emoji 主区/杂项符号/装饰箭头/区域旗帜/变体选择符/零宽连接符。
     * 保留 CJK 标点（U+3000-303F）与全角字符（U+FF00-FFEF）——中文语调靠它们
     */
    private static boolean isNoiseSymbol(int cp) {
        // emoji 主区（含补充符号）
        // 杂项符号与装饰（☀✂✅…）
        // 箭头星号补充（⭐⬆…）
        // 常用箭头
        // 区域指示旗帜
        return cp >= 0x1F000 && cp <= 0x1FAFF || cp >= 0x2600 && cp <= 0x27BF || cp >= 0x2B00 && cp <= 0x2BFF || cp >= 0x2190 && cp <= 0x21FF || cp == 0xFE0F || cp == 0x200D;     // 变体选择符 / 零宽连接符
    }
}
