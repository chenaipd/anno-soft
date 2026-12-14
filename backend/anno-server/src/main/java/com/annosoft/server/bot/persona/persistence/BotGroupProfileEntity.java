package com.annosoft.server.bot.persona.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 群档案（bot_group_profile）：bot 的本地知识库——关系、话题、群氛围，自由文本由使用方
 * 手工维护（改库即时生效）。人格在 bot_ai_preset（怎么说），本表只管内容（知道什么），
 * preset_key 指向本群使用的人格预设；成员档案在 bot_group_member（事件自动建档）。
 */
@Data
@TableName("bot_group_profile")
public class BotGroupProfileEntity {

    /**
     * 自增主键
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 群号
     */
    private Long groupId;

    /**
     * 群名称
     */
    private String groupName;

    /**
     * 本群使用的人格预设（bot_ai_preset.preset_key），为空走默认配置
     */
    private String presetKey;

    /**
     * 人物关系/背景故事
     */
    private String relations;

    /**
     * 常聊话题与群氛围
     */
    private String topics;

    /**
     * 其他设定（对 bot 的特殊要求等）
     */
    private String notes;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;
}
