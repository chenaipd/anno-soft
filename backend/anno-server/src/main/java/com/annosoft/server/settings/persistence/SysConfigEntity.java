package com.annosoft.server.settings.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 系统配置（sys_config）：DB 覆盖 yml 默认值的二级配置源，一域一行。
 * config_value 为 JSON 对象，键是完整属性键（如 anno.onebot.group.daily-quota），
 * 值统一字符串（列表逗号分隔）。建表 DDL 由使用方自行执行。
 */
@Data
@TableName("sys_config")
public class SysConfigEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 配置域键（如 bot.group）
     */
    private String configKey;

    /**
     * 覆盖项 JSON（完整属性键 → 字符串值）
     */
    private String configValue;

    private LocalDateTime updateTime;
}