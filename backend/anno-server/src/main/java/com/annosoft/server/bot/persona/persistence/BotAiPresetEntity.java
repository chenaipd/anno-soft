package com.annosoft.server.bot.persona.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 系统预设（bot_ai_preset）：应用按 preset_key 取用 system_prompt，改库立即生效。
 * 建表与预置数据 DDL 见 CLAUDE.md「QQ 机器人」章节（由使用方在 MySQL 中自行执行）。
 */
@Data
@TableName("bot_ai_preset")
public class BotAiPresetEntity {

    /**
     * 自增主键
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 预设键，应用按 key 取用（如 qq_bot）
     */
    private String presetKey;

    /**
     * 预设名称（备注用）
     */
    private String name;

    /**
     * 系统提示词
     */
    private String systemPrompt;

    /**
     * 1 = 启用 / 0 = 停用（停用后走代码内置默认）
     */
    private Integer enabled;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;
}
