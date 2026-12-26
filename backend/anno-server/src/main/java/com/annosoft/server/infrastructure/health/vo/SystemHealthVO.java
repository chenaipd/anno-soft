package com.annosoft.server.infrastructure.health.vo;

import java.util.List;

/**
 * 系统健康总览 VO：后端 / MySQL / Redis / OneBot 协议端与 QQ 登录态 / GPT-SoVITS / 点唱歌声服务 / RAG 向量库
 * 的一次只读体检快照，前端系统健康页轮询展示
 */
public record SystemHealthVO(
        long generatedAt,
        long uptimeSeconds,
        String overallStatus,
        String overallLabel,
        List<ServiceStatus> services,
        BotLoginStatus botLogin,
        AutostartInfo autostart) {

    /**
     * 单个组件探测结果：status = up / degraded / down / disabled
     */
    public record ServiceStatus(
            String key,
            String name,
            String status,
            String statusLabel,
            long latencyMs,
            String detail,
            String endpoint,
            boolean critical) {
    }

    /**
     * 协议端与 QQ 登录状态：已登录给 QQ 号/昵称；未登录给 WebUI 入口、二维码图（data URL）与过期/停刷提示
     */
    public record BotLoginStatus(
            boolean enabled,
            boolean reachable,
            boolean loggedIn,
            Long userId,
            String nickname,
            String accountQq,
            String apiBaseUrl,
            String webuiUrl,
            long latencyMs,
            String message,
            boolean qrAvailable,
            String qrImageDataUrl,
            String qrUrl,
            String qrExpiredMessage,
            boolean qrExpired,
            boolean qrStopped,
            long qrUpdatedAt,
            String logFile) {
    }

    /**
     * 自动拉起配置摘要
     */
    public record AutostartInfo(
            boolean enabled,
            boolean botEnabled,
            String botCommand,
            String logName,
            String llbotLogFile,
            boolean gptsovitsEnabled,
            int botReadyTimeoutSeconds) {
    }
}
