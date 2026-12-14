package com.annosoft.server.bot.groupchat.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * 群聊对话配置，前缀 anno.onebot.group（record 构造器绑定）。
 * 阈值型参数改动需重启；人格/知识类内容走 bot_ai_preset / bot_group_profile 表，改库即时生效。
 *
 * @param enabled                        群聊回复总开关（false = 现状只落库记录不对话）
 * @param presetKey                      默认群聊人格预设（bot_ai_preset.preset_key），群档案里可按群覆盖
 * @param wakeWords                      唤醒词（消息纯文本包含即触发，忽略大小写）
 * @param contextMaxMessages             群聊上下文最多保留条数
 * @param contextWindowMinutes           群聊上下文时间窗口（分钟）——窗口和条数双约束
 * @param repliesPerMinute               每群发言限流（次/分钟）
 * @param cooldownSeconds                发言后冷却秒数（连续发言强制静默，防刷屏）
 * @param dailyQuota                     每群每日发言配额（token 成本硬顶）
 * @param maxOutputTokens                群聊 AI 输出 token 上限（仅群聊调用生效，短回复自保）
 * @param chatter                        闲聊参与开关：普通消息（未 @ / 无唤醒词）也进 AI 决策，模型自行判断
 *                                       是否插话（NO_REPLY 兜底）。开启后每条有文本的群消息都会调一次 AI，
 *                                       token 消耗与群消息量成正比；小群可开，大群建议关
 * @param dryRunGroups                   调试群号列表：群内 AI 决策全流程照走，但回复只打日志不真实发送
 *                                       （上下文/落库照常 status=dry_run，闸门不计数不冷却，便于连续观察）
 * @param voiceAllGroups                 语音全开群号列表：群内所有回复都转语音发出（配合朋花等语音人格）。
 *                                       AI 漏写 [VOICE:情绪] 标记时代码强制兜底转语音（情绪走默认），
 *                                       提示词也按「每条必须」口径拼装；TTS 失败仍降级文字，回复不丢。
 *                                       需要 anno.voice.enabled=true
 * @param proactiveEnabled               主动说话开关：定时唤醒检查各群，条件满足时由 AI 自决是否插话（默认关）
 * @param proactiveCheckSeconds          主动说话检查周期（秒，@Scheduled fixedDelay）；周期内的唤醒本身零 token
 * @param proactiveMinIntervalMinutes    同群两次主动说话的最小间隔（分钟）；被动回复不受此限（走闸门冷却）
 * @param proactiveProbability           条件全过时的说话概率（0-1）：提供随机性，说话时刻离散不机械
 * @param proactiveQuietHours            主动说话静默时段 HH:mm-HH:mm（支持跨零点），时段内整轮跳过
 * @param stickerFreshDays               动画表情新鲜度窗口（天）：只从窗口内出现的表情里选取（选材口味，
 *                                       非直链有效期——字节本地缓存后发送不再依赖直链）
 * @param stickerStoreDir                表情字节缓存目录（相对工作目录）：收集时异步落盘，发送优先
 *                                       file:// 本地文件——直链 rkey 有效期远短于 fresh-days 窗口，
 *                                       只存 url 的表情过不了几天就 403
 * @param chatterDecisionIntervalSeconds 闲聊插话决策窗口（秒）：同群窗口内最多掷一次骰进 AI，
 *                                       否则一个人连发 5 条就会被连掷 5 次（40% 实际变 92%）
 * @param chatterMinHumanMessages        对话流动性门槛（消息维度）：距 bot 上次发言已有这么多条他人消息
 *                                       即视为话题在流动，可以插话——活跃聊天由它主导回复节奏
 * @param chatterMinIntervalSeconds      对话流动性门槛（时间维度）：距 bot 上次发言已过这么多秒即视为
 *                                       可以再开口——节奏慢的群/单人慢聊不必攒满条数。与条数是「或」的关系，
 *                                       两者都不满足（bot 刚说完且话不多）才拦
 * @param chatterProbability             决策窗口内的插话概率（0-1）：未中则本窗口静默，零 AI 调用
 */
@ConfigurationProperties(prefix = "anno.onebot.group")
public record GroupChatProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("qq_bot_group") String presetKey,
        @DefaultValue("anno") List<String> wakeWords,
        @DefaultValue("20") int contextMaxMessages,
        @DefaultValue("5") int contextWindowMinutes,
        @DefaultValue("4") int repliesPerMinute,
        @DefaultValue("60") int cooldownSeconds,
        @DefaultValue("200") int dailyQuota,
        // websearch 上线后模型会写多段长回复，120 会把「想再搜一次」的输出腰斩：实测 2026-11-13 一条
        // ~115 字回复在 120 处被 finish_reason=length 掐断，计划的第二次搜索未发出，半截话直接进群。
        // 400 只是截断保险不是目标长度，多数短回复消耗不变
        @DefaultValue("400") int maxOutputTokens,
        @DefaultValue("true") boolean chatter,
        @DefaultValue("") List<Long> dryRunGroups,
        @DefaultValue("") List<Long> voiceAllGroups,
        @DefaultValue("false") boolean proactiveEnabled,
        @DefaultValue("300") int proactiveCheckSeconds,
        @DefaultValue("45") int proactiveMinIntervalMinutes,
        @DefaultValue("0.3") double proactiveProbability,
        @DefaultValue("00:00-08:00") String proactiveQuietHours,
        @DefaultValue("3") int stickerFreshDays,
        @DefaultValue("data/bot-stickers") String stickerStoreDir,
        @DefaultValue("60") int chatterDecisionIntervalSeconds,
        @DefaultValue("8") int chatterMinHumanMessages,
        @DefaultValue("180") int chatterMinIntervalSeconds,
        @DefaultValue("0.65") double chatterProbability) {
}
