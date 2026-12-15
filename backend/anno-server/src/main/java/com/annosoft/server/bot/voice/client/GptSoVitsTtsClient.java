package com.annosoft.server.bot.voice.client;

import cn.hutool.http.Header;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.annosoft.server.bot.voice.config.BotVoiceProperties;
import com.annosoft.server.bot.voice.config.BotVoiceSettings;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import com.annosoft.server.bot.voice.service.BotTtsProvider;

/**
 * GPT-SoVITS TTS 提供方：调本机 api_v2（MPS 单实例，Mac Apple Silicon）。
 * 对接口径全部以《GPT-SoVITS-对接说明.md》实测文档为准：
 * <ul>
 *   <li>GET + query 调用（文档实测最稳路径），参数名 text_lang/prompt_lang（不是老教程的
 *       text_language）；参数值 UTF-8 URL 编码、空格转 %20（台词/路径含空格与全角字符）；</li>
 *   <li>参考音频与 prompt_text 不做静态配置，从六角色分享包 {@code 参考索引.json} 解析：
 *       构造期一次读入**全部情绪组**（每个情绪 = 该组 references[0] 的音频+台词）；
 *       情绪决定音色表现（ref_audio 决定音色+情绪），角色权重与情绪无关（权重按角色一对）；</li>
 *   <li>情绪解析（按调用传入）：优先 AI 在 [VOICE:情绪] 指定的 token → 先按情绪 key 精确匹配
 *       再按中文标签匹配 → 都不中回退 yml emotion（配置的默认）→ 最后回退索引 default_emotion
 *       （文档要求的兜底语义），回退打 warn 便于发现 AI 用了不存在的情绪；</li>
 *   <li>角色权重切换：首次合成前应用配置角色的一对权重（/set_gpt_weights + /set_sovits_weights，
 *       同步阻塞返回 200 即完成，服务端全局锁与 /tts 天然互斥）；成功才记忆「已应用」，失败
 *       本轮降级文字、下轮重试——避免暂时失败后被永久跳过、用错角色权重；</li>
 *   <li>串行化：MPS 单进程只有单模型实例，/tts 并发会在服务端排队甚至超时——synthesize 整体
 *       synchronized（切换+合成串行，bot 侧主动/被动并发到达也安全）；</li>
 *   <li>失败形态：HTTP 400 + JSON body（{"message":"tts failed",...}），content-type 非 audio
 *       即视为失败读出 body 进日志；成功响应体即 wav 字节（16bit 单声道 32kHz）。</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "anno.voice", name = "enabled", havingValue = "true")
public class GptSoVitsTtsClient implements BotTtsProvider {

    private final BotVoiceSettings settings;

    /** 全情绪组解析结果：情绪 key → 该组 references[0] 的（参考音频绝对路径, 台词） */
    private final Map<String, Resolved> emotionsByKey;

    /** 情绪中文标签 → key（AI 可能输出标签而非 key，双路匹配） */
    private final Map<String, String> keyByLabel;

    /** 参考索引的 default_emotion（最终兜底） */
    private final String defaultEmotionKey;

    /** 角色权重是否已应用（进程内一次性；服务端自身加载的默认权重可能不是配置角色） */
    private volatile boolean weightsApplied = false;

    public GptSoVitsTtsClient(BotVoiceSettings settings) {
        this.settings = settings;
        ParsedEmotions parsed = resolveEmotions(settings.current());
        this.emotionsByKey = parsed.byKey();
        this.keyByLabel = parsed.keyByLabel();
        this.defaultEmotionKey = parsed.defaultKey();
    }

    /** 参考音频解析结果：refAudio 为参考音频绝对路径，promptText 为其台词原文 */
    private record Resolved(String refAudio, String promptText) {
    }

    /** 情绪解析汇总：key→参考音频、标签→key、默认 key */
    private record ParsedEmotions(Map<String, Resolved> byKey, Map<String, String> keyByLabel, String defaultKey) {
    }

    @Override
    public String name() {
        return "gptsovits";
    }

    @Override
    public Map<String, String> emotions() {
        Map<String, String> result = new LinkedHashMap<>();
        emotionsByKey.keySet().forEach(key -> result.put(key, labelOf(key)));
        return result;
    }

    private String labelOf(String key) {
        return keyByLabel.entrySet().stream()
                .filter(e -> e.getValue().equals(key))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElse(key);
    }

    @Override
    public synchronized byte[] synthesize(String text, String lang, String emotion) {
        if (emotionsByKey.isEmpty()) {
            log.warn("GPT-SoVITS 参考音频未就绪（pack-root/character 未配置或参考索引解析失败），跳过合成");
            return null;
        }
        String emotionKey = resolveEmotionKey(emotion);
        Resolved reference = emotionsByKey.get(emotionKey);
        if (reference == null) {
            log.warn("GPT-SoVITS 情绪组无参考音频: {}", emotionKey);
            return null;
        }
        try {
            if (!weightsApplied) {
                if (!applyWeights()) {
                    return null; // 权重没切成就合成会用错角色，宁可本轮降级文字
                }
                weightsApplied = true;
            }
            String url = settings.current().baseUrl() + "/tts?"
                    + "text=" + urlEncode(text)
                    + "&text_lang=" + urlEncode(lang)
                    + "&ref_audio_path=" + urlEncode(reference.refAudio())
                    + "&prompt_text=" + urlEncode(reference.promptText())
                    + "&prompt_lang=" + urlEncode(settings.current().promptLang())
                    + "&media_type=" + urlEncode(settings.current().mediaType())
                    + "&speed_factor=" + settings.current().speedFactor();
            try (HttpResponse resp = HttpUtil.createGet(url)
                    .timeout(settings.current().timeoutMillis())
                    .execute()) {
                String contentType = resp.header(Header.CONTENT_TYPE);
                if (!resp.isOk() || contentType == null || !contentType.startsWith("audio")) {
                    log.warn("GPT-SoVITS 合成失败: status={}, contentType={}, body={}",
                            resp.getStatus(), contentType, abbreviate(resp.body()));
                    return null;
                }
                return resp.bodyBytes();
            }
        } catch (Exception e) {
            log.error("GPT-SoVITS 调用异常: baseUrl={}", settings.current().baseUrl(), e);
            return null;
        }
    }

    /**
     * 情绪 token → 情绪 key。优先级：AI 标记里的 token（先 key 后中文标签）→ yml emotion
     * （同样 key/标签双匹配）→ 索引 default_emotion。任何一步匹配失败都留在下一步，回退打 warn
     */
    private String resolveEmotionKey(String token) {
        for (String candidate : new String[]{token, settings.current().emotion().isBlank() ? null : settings.current().emotion()}) {
            if (candidate == null || candidate.isBlank()) {
                continue;
            }
            String normalized = candidate.strip();
            if (emotionsByKey.containsKey(normalized)) {
                return normalized;
            }
            String byLabel = keyByLabel.get(normalized);
            if (byLabel != null) {
                return byLabel;
            }
            log.warn("GPT-SoVITS 情绪「{}」不存在（可用: {}），降级下一优先级", normalized, emotionsByKey.keySet());
        }
        return defaultEmotionKey;
    }

    /**
     * 从六角色分享包解析全部情绪组：{@code {pack-root}/{character}/推荐参考/参考索引.json} →
     * 每个 emotion_group 取 references[0]（audio 相对路径拼 pack-root，text 字段即 prompt_text）。
     * 情绪组缺失回退 default_emotion；文件级失败返回空 Map（语音整体降级文字，不阻断启动）
     */
    private static ParsedEmotions resolveEmotions(BotVoiceProperties props) {
        if (props.packRoot().isBlank() || props.character().isBlank()) {
            return new ParsedEmotions(Map.of(), Map.of(), "");
        }
        try {
            Path indexFile = Path.of(props.packRoot(), props.character(), "推荐参考", "参考索引.json");
            JSONObject index = JSONUtil.parseObj(Files.readString(indexFile));
            JSONObject groups = index.getJSONObject("emotion_groups");
            if (groups == null || groups.isEmpty()) {
                throw new IllegalStateException("参考索引无 emotion_groups");
            }
            String defaultKey = index.getStr("default_emotion", "normal");
            Map<String, Resolved> byKey = new LinkedHashMap<>();
            Map<String, String> keyByLabel = new LinkedHashMap<>();
            for (String key : groups.keySet()) {
                JSONObject group = groups.getJSONObject(key);
                if (group == null) {
                    continue;
                }
                JSONArray references = group.getJSONArray("references");
                if (references == null || references.isEmpty()) {
                    log.warn("参考索引情绪组 {} 无 references，跳过", key);
                    continue;
                }
                JSONObject first = references.getJSONObject(0);
                Path audioPath = Path.of(props.packRoot(), first.getStr("audio", ""));
                if (!Files.exists(audioPath)) {
                    log.warn("参考音频文件不存在，跳过情绪组 {}: {}", key, audioPath);
                    continue;
                }
                byKey.put(key, new Resolved(audioPath.toString(), first.getStr("text", "")));
                String label = group.getStr("label", "");
                if (!label.isBlank()) {
                    keyByLabel.put(label.strip(), key);
                }
            }
            if (byKey.isEmpty()) {
                throw new IllegalStateException("参考索引无可用情绪组");
            }
            if (!byKey.containsKey(defaultKey)) {
                defaultKey = byKey.keySet().iterator().next();
                log.warn("default_emotion 不在可用情绪组中，回退 {}", defaultKey);
            }
            log.info("GPT-SoVITS 情绪已解析: character={}, emotions={}, default={}",
                    props.character(), byKey.keySet(), defaultKey);
            return new ParsedEmotions(byKey, keyByLabel, defaultKey);
        } catch (Exception e) {
            log.error("GPT-SoVITS 情绪解析失败（语音将降级文字）: packRoot={}, character={}",
                    props.packRoot(), props.character(), e);
            return new ParsedEmotions(Map.of(), Map.of(), "");
        }
    }

    /** 角色权重切换（GPT 与 SoVITS 是一对，两个接口都要调；同步阻塞返回 200 即完成）。
     * 权重文件名规律文档已核实六角色一致：{角色}/模型/{角色}_GPT_e8.ckpt / _SoVITS_e8.pth。
     * 全部成功返回 true；任一失败 false（调用方本轮降级，下轮重新尝试） */
    private boolean applyWeights() {
        String character = settings.current().character();
        if (character.isBlank()) {
            return false;
        }
        String gptWeights = Path.of(settings.current().packRoot(), character, "模型", character + "_GPT_e8.ckpt").toString();
        String sovitsWeights = Path.of(settings.current().packRoot(), character, "模型", character + "_SoVITS_e8.pth").toString();
        boolean gptOk = switchWeights("/set_gpt_weights", gptWeights, "GPT 权重");
        boolean sovitsOk = switchWeights("/set_sovits_weights", sovitsWeights, "SoVITS 权重");
        if (gptOk && sovitsOk) {
            log.info("GPT-SoVITS 角色权重已应用: {}", character);
            return true;
        }
        return false;
    }

    private boolean switchWeights(String endpoint, String weightsPath, String desc) {
        try (HttpResponse resp = HttpUtil.createGet(settings.current().baseUrl() + endpoint + "?weights_path=" + urlEncode(weightsPath))
                .timeout(settings.current().timeoutMillis())
                .execute()) {
            if (!resp.isOk()) {
                log.warn("{} 切换失败: status={}, body={}", desc, resp.getStatus(), abbreviate(resp.body()));
                return false;
            }
            return true;
        } catch (Exception e) {
            log.warn("{} 切换异常: {}", desc, weightsPath, e);
            return false;
        }
    }

    /** UTF-8 URL 编码；URLEncoder 的 + 在 query 语义也是空格，按文档实测口径统一转 %20 */
    private static String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        String oneLine = text.replace('\n', ' ').strip();
        return oneLine.length() <= 100 ? oneLine : oneLine.substring(0, 100) + "...";
    }
}
