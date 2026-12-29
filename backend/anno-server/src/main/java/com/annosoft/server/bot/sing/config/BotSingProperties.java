package com.annosoft.server.bot.sing.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 点唱歌声配置，前缀 anno.sing（record 构造器绑定，主类 @ConfigurationPropertiesScan 注册）。
 * AI 回复末尾输出 [SING:歌名 歌手] 标记 → 网易云搜歌/下载原曲/歌词选副歌 → 上传到局域网 Windows
 * 台式机歌声服务（Seed-VC 零样本歌声转换 + 伴奏混音）→ 文字回复发出后异步补发语音条。
 * 台式机歌声服务为独立 Python HTTP 服务（/health、/sing），地址与 token 由本配置指定。
 *
 * @param enabled             点唱总开关（false = 提示词不出现 [SING]，Bean 不装配，行为与从前一致）
 * @param baseUrl             台式机歌声服务地址（http://<局域网IP>:9881）；留空 = 未就绪，
 *                            不向 AI 宣告点唱能力（台式机就绪后在配置中心填地址即热生效）
 * @param token               台式机鉴权 token（对应其 config.env 的 SING_API_TOKEN）
 * @param voiceId             预置音色名 = 台式机 voices/&lt;voice-id&gt;.wav（B2 默认 hotaru_sing）
 * @param dailyLimitPerGroup  每群每日点唱上限（首）：台式机单任务占满显存 1~2 分钟，超限当天静默不唱；
 *                            私聊不受此限（私聊限流已由 OneBotRateLimiter 兜底）
 * @param clipDurationSeconds 截取高潮段时长（秒）：默认 30（建议 30~60，上限 60 防 B2 链路超时）
 * @param diffusionSteps      Seed-VC 扩散步数（10~50，B2 推荐 45；越高越细腻越慢）
 * @param timeoutMillis       点唱 HTTP 读取超时（毫秒）：台式机任务预算 240s，留足 300s
 * @param storeDir            翻唱成品与副歌定位缓存目录（相对工作目录）：{store-dir}/{voice}/{songId}-{dur}s.mp3
 */
@ConfigurationProperties(prefix = "anno.sing")
public record BotSingProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("") String baseUrl,
        @DefaultValue("") String token,
        @DefaultValue("hotaru_sing") String voiceId,
        @DefaultValue("3") int dailyLimitPerGroup,
        @DefaultValue("30") int clipDurationSeconds,
        @DefaultValue("45") int diffusionSteps,
        @DefaultValue("300000") int timeoutMillis,
        @DefaultValue("data/bot-songs") String storeDir) {
}
