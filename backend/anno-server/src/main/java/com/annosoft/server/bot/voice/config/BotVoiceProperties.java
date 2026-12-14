package com.annosoft.server.bot.voice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 语音回复配置，前缀 anno.voice（record 构造器绑定，主类 @ConfigurationPropertiesScan 注册）。
 * TTS 提供方按 provider 路由（重启生效）：edge = 微软 Edge TTS（免费无 key，中文神经音色）；
 * gptsovits = 本机 GPT-SoVITS api_v2（六角色分享包的日语克隆音色）；auto = 语言自动路由
 * （回复含日文假名 → gptsovits，其余 → edge）。两提供方的配置项并存互不干扰。
 *
 * @param enabled       语音回复总开关（false = 无语音能力，AI 提示词不出现 [VOICE]，行为与从前完全一致）
 * @param provider      TTS 提供方：edge / gptsovits / auto（配其他值启动即失败）
 * @param edgeVoice     Edge TTS 音色（zh-CN-XiaoyiNeural 晓伊=活泼女声 / XiaoxiaoNeural 晓晓=稳重女声 /
 *                      YunxiNeural 云希=阳光男声等，完整列表见 Edge 朗读声音页；音色名同时决定 SSML 语言）
 * @param baseUrl       【gptsovits】api_v2 服务根地址（/tts、/set_gpt_weights、/set_sovits_weights 拼在其后）
 * @param packRoot      【gptsovits】六角色分享包根目录（参考索引.json 与权重文件从这里解析）
 * @param character     【gptsovits】角色名（分享包目录名，如 朋花/萤/凪/茉幌/枣/奏多；首次合成前自动切权重）
 * @param emotion       【gptsovits】默认情绪（AI 未在 [VOICE:情绪] 里指定时的兜底；空 = 用参考索引
 *                      的 default_emotion。AI 指定的情绪按 key/中文标签双路匹配，都不中最终回退 default_emotion）
 * @param promptLang    【gptsovits】参考音频台词语种（分享包素材为日语 → ja；合成文本语种不在此配，
 *                      由路由按实际文本语言传）
 * @param mediaType     【gptsovits】返回音频格式（wav 无额外依赖最稳；服务端装有 ffmpeg 时可换 mp3 省请求体体积）
 * @param speedFactor   语速倍率（1.0 原速；edge 按 SSML rate 换算，gptsovits 按 speed_factor 透传）
 * @param maxChars      朗读文本上限（字）：超出在句末标点处截断——60 字 ≈ 15s 语音，群聊再长没人听完
 * @param timeoutMillis TTS 调用超时（毫秒）：edge 用于整场 WS 会话；gptsovits 用于 HTTP 请求
 *                      （首个请求含模型预热约 14s，热状态 RTF≈0.85）
 * @param translateEnabled 日语语音中文字幕开关：语音发出后异步调 AI 翻译日语原文，作为独立第二条
 *                      文字消息引用补发（不进上下文/不过闸门，见 BotVoiceTranslator）；仅日语语音
 *                      生效，中文语音不翻译。与 enabled 同生灭（总开关关时字幕 Bean 也不存在）
 */
@ConfigurationProperties(prefix = "anno.voice")
public record BotVoiceProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("edge") String provider,
        @DefaultValue("zh-CN-XiaoyiNeural") String edgeVoice,
        @DefaultValue("http://127.0.0.1:9880") String baseUrl,
        @DefaultValue("") String packRoot,
        @DefaultValue("") String character,
        @DefaultValue("") String emotion,
        @DefaultValue("zh") String promptLang,
        @DefaultValue("wav") String mediaType,
        @DefaultValue("1.0") double speedFactor,
        @DefaultValue("60") int maxChars,
        @DefaultValue("30000") int timeoutMillis,
        @DefaultValue("false") boolean translateEnabled) {

    /**
     * 开语音时的启动期校验：provider 合法 + 所选提供方的硬前置齐备（fail-fast 给明确提示）。
     * auto 模式不硬性要求 gptsovits 配置齐备（未配置时日文回复降级文字，Speaker 构造期 warn 提醒）
     */
    public void validate() {
        if (!enabled) {
            return;
        }
        switch (provider) {
            case "edge", "auto" -> {
                // 无硬前置：edge 的 DRM 令牌本地生成、音色有默认值；auto 的日语路由缺 gptsovits 配置只是降级
            }
            case "gptsovits" -> {
                if (packRoot.isBlank() || character.isBlank()) {
                    throw new IllegalStateException(
                            "anno.voice.provider=gptsovits 需要同时配置 anno.voice.pack-root 与 anno.voice.character"
                                    + "（六角色分享包根目录与角色名，参考音频从包内参考索引.json 解析）");
                }
            }
            default -> throw new IllegalStateException(
                    "anno.voice.provider 只支持 edge / gptsovits / auto，当前: " + provider);
        }
    }
}
