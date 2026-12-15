package com.annosoft.server.aichat;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Web 聊天可选模型，前缀 anno.ai.chat（record 构造器绑定，主类 @ConfigurationPropertiesScan 注册）。
 * 每项一个独立 OpenAI 兼容端点；proxy 可选（host:port），供 Gemini 等需代理的端点使用，留空直连。
 */
@ConfigurationProperties(prefix = "anno.ai.chat")
public record ChatModelProperties(List<Model> models) {

    public record Model(String id, String label, String baseUrl, String apiKey, String proxy) {
    }
}