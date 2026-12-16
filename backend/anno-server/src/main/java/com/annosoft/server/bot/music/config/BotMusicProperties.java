package com.annosoft.server.bot.music.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 音乐卡片分享配置，前缀 anno.music（record 构造器绑定，主类 @ConfigurationPropertiesScan 注册）。
 * AI 回复末尾输出 [MUSIC:歌名 歌手] 标记 → 网易云搜歌 → 文字/语音发出后独立补发一张音乐卡片
 * （NapCat [CQ:music,type=163,id=x]，经音卡签名服务转 JSON 卡片，群聊私聊同一转换器）。
 *
 * @param enabled            音乐分享总开关（false = 提示词不出现 [MUSIC]，Bean 不装配，行为与从前一致）
 * @param dailyLimitPerGroup 每群每日分享上限（张）：音卡走第三方签名服务，超限当天静默不分享（防刷屏）；
 *                           私聊不受此限（私聊限流已由 OneBotRateLimiter 兜底）
 */
@ConfigurationProperties(prefix = "anno.music")
public record BotMusicProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("10") int dailyLimitPerGroup) {
}