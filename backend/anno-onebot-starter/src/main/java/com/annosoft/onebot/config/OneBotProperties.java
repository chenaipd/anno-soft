package com.annosoft.onebot.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * OneBot 模块配置项，前缀 anno.onebot。
 * record 构造器绑定（与 {@code AnnoAuthProperties} 同一套约定）：不可变、无 setter；
 * String 组件必须用 @DefaultValue 声明缺省值（否则绑定为 null）。
 * <p>
 * enabled 开关由 {@code OneBotAutoConfiguration} 的 @ConditionalOnProperty 消费。
 * <p>
 * token 拆成两个是刻意的：协议端（NapCat / LLBot 等）的「事件上报」与「HTTP API」
 * 是两个相互独立的 token 字段（各自生成），后端若共用一个值就要求人工把两处改成一致；
 * 拆开后每个方向只与对应配置项保持一致，配置即所见即所得。
 *
 * @param enabled     是否启用 QQ 机器人（事件接收 + 发送客户端）
 * @param reportToken 上报校验 token：与协议端「事件上报」配置一致
 * @param apiToken    API 鉴权 token：与协议端「HTTP 服务」配置一致
 * @param apiBaseUrl  OneBot HTTP API 地址（send_private_msg / send_group_msg 等动作）
 * @param reportReply 上报应答体风格：json-empty=200 回 {}（NapCat 需要，防止其按 JSON 解析报错）；
 *                    no-content=204 空体（LLBot 跳过快速操作解析）
 */
@ConfigurationProperties(prefix = "anno.onebot")
public record OneBotProperties(
        boolean enabled,
        @DefaultValue("") String reportToken,
        @DefaultValue("") String apiToken,
        @DefaultValue("http://127.0.0.1:3000") String apiBaseUrl,
        @DefaultValue("json-empty") String reportReply) {
}
