package com.annosoft.server.bot.voice.config;

import com.annosoft.server.settings.model.FieldMeta;
import com.annosoft.server.settings.service.SettingsDomain;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.annosoft.server.settings.model.FieldMeta.Type.BOOL;
import static com.annosoft.server.settings.model.FieldMeta.Type.DECIMAL;
import static com.annosoft.server.settings.model.FieldMeta.Type.ENUM;
import static com.annosoft.server.settings.model.FieldMeta.Type.INT;
import static com.annosoft.server.settings.model.FieldMeta.Type.TEXT;

/**
 * 语音回复配置持有器：provider/音色/情绪/语速等每次合成实时读，热生效；
 * enabled/translate-enabled 挂 Bean 装配、pack-root/character 构造期读参考索引，需重启。
 */
@Component
@Order(20)
public class BotVoiceSettings implements SettingsDomain {

    private volatile BotVoiceProperties current;

    public BotVoiceSettings(BotVoiceProperties props) {
        this.current = props;
    }

    public BotVoiceProperties current() {
        return current;
    }

    @Override
    public void refresh(Object merged) {
        this.current = (BotVoiceProperties) merged;
    }

    @Override
    public String key() {
        return "bot.voice";
    }

    @Override
    public String title() {
        return "语音回复";
    }

    @Override
    public String description() {
        return "双 TTS 提供方与语言自动路由；开关/分享包/字幕改动需重启，其余保存即生效";
    }

    @Override
    public String prefix() {
        return "anno.voice";
    }

    @Override
    public Class<?> shape() {
        return BotVoiceProperties.class;
    }

    @Override
    public List<FieldMeta> fields() {
        return List.of(
                FieldMeta.of("enabled", "语音总开关", BOOL, "关闭后无语音能力，提示词不出现 [VOICE]；Bean 装配需重启").needsRestart(),
                FieldMeta.of("provider", "TTS 提供方", ENUM, "auto=含日文假名走 gptsovits 其余走 edge；热切换，gptsovits 缺分享包配置时日文降级文字")
                        .options("edge", "gptsovits", "auto"),
                FieldMeta.of("edge-voice", "Edge 音色", TEXT, "如 zh-CN-XiaoyiNeural 晓伊/XiaoxiaoNeural 晓晓/YunxiNeural 云希，音色名决定语言"),
                FieldMeta.of("base-url", "SoVITS 服务地址", TEXT, "api_v2 根地址，/tts 与权重切换接口拼在其后"),
                FieldMeta.of("pack-root", "分享包根目录", TEXT, "六角色分享包根目录；构造期读参考索引，改后需重启").needsRestart(),
                FieldMeta.of("character", "SoVITS 角色", TEXT, "分享包目录名（朋花/萤/凪/茉幌/枣/奏多）；构造期解析，改后需重启").needsRestart(),
                FieldMeta.of("emotion", "默认情绪", TEXT, "AI 未指定 [VOICE:情绪] 时的兜底；空=参考索引 default_emotion"),
                FieldMeta.of("prompt-lang", "参考台词语种", ENUM, "分享包素材为日语 → ja").options("zh", "ja"),
                FieldMeta.of("media-type", "音频格式", ENUM, "wav 最稳；服务端有 ffmpeg 可换 mp3 省体积").options("wav", "mp3"),
                FieldMeta.of("speed-factor", "语速倍率", DECIMAL, "1.0 原速").range(0.5, 2),
                FieldMeta.of("max-chars", "朗读字数上限", INT, "超出在句末标点截断，60 字 ≈ 15s 语音").range(10, 500),
                FieldMeta.of("timeout-millis", "调用超时（毫秒）", INT, "首个请求含模型预热约 14s，留足余量").range(1000, 120000),
                FieldMeta.of("translate-enabled", "日语中文字幕", BOOL, "语音后异步翻译引用补发；Bean 装配需重启").needsRestart());
    }
}