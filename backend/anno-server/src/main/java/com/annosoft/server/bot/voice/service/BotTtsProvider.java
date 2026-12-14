package com.annosoft.server.bot.voice.service;

import java.util.Map;

/**
 * TTS 提供方契约：把（已清洗的）朗读文本合成为音频字节。
 * 实现按 anno.voice.provider 路由（edge / gptsovits / auto），由 {@link BotVoiceSpeaker} 委托调用。
 * 失败一律返回 null（不抛异常），调用方降级发文字——语音失败不能丢回复。
 */
public interface BotTtsProvider {

    /** 提供方名（与 anno.voice.provider 值一致，日志观测用） */
    String name();

    /**
     * 支持的情绪选项（key → 中文标签，供 AI 提示词拼装），如 joy(开心)。
     * 空 Map = 该提供方无情绪概念（edge），提示词退回纯 [VOICE] 标记
     */
    default Map<String, String> emotions () {
        return Map.of();
    }

    /**
     * 文本合成语音（秒级阻塞 IO，调用方在虚拟线程上）。
     *
     * @param text 清洗后的朗读文本（清洗由 {@link BotVoiceSpeaker#cleanForSpeech} 统一做，
     *             实现不需要再处理 emoji/markdown）
     * @param lang 实际文本语言（zh / ja，由路由按假名检测得出）：text_lang 类参数用；
     *             音色名已绑定语言的实现（edge）可忽略
     * @param emotion 情绪（AI 在 [VOICE:情绪] 里指定，可为 null）：gptsovits 按它选参考音频
     *                （音色+情绪由 ref_audio 决定）；无法匹配时实现自行回退默认情绪
     * @return 音频字节（格式随实现：edge=mp3，gptsovits=media_type 配置）；失败返回 null
     */
    byte[] synthesize (String text, String lang, String emotion);
}
