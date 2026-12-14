package com.annosoft.server.bot.vision.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 图像理解配置，前缀 anno.vision（record 构造器绑定）。
 *
 * @param enabled 图像理解开关：收到群图片时异步调视觉模型转述，描述进群聊上下文
 * @param model   视觉模型名（独立于主对话模型 spring.ai.openai.chat.model——主脑保持
 *                deepseek-chat 不动，视觉走支持图片输入的 flash 模型，按请求覆盖）
 */
@ConfigurationProperties(prefix = "anno.vision")
public record BotVisionProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("deepseek-flash") String model) {
}
