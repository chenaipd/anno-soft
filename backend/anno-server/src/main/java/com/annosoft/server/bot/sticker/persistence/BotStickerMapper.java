package com.annosoft.server.bot.sticker.persistence;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 表情库 Mapper：通用 CRUD 来自 BaseMapper；自写语句为收集 upsert（去重保鲜）
 * 与新鲜表情批量查询（发送选取用）
 */
@Mapper
public interface BotStickerMapper extends BaseMapper<BotStickerEntity> {

    /**
     * 收集动画表情：新表情插入、老表情刷新直链/来源并累计次数。summary 恒为「动画表情」
     * （商城表情为表情名）。
     * alias 新语法（VALUES() 自 MySQL 8.0.20 起弃用），要求 MySQL 8.0.19+；
     * 自增引用必须表名限定——alias 语法下 ODKU 裸列名与别名行同名列歧义（1052，实测报错）
     */
    @Insert("""
            INSERT INTO bot_sticker (file_key, summary, url, source_chat, hit_count, last_seen, create_time)
            VALUES (#{fileKey}, #{summary}, #{url}, #{sourceChat}, 1, NOW(), NOW()) AS new
            ON DUPLICATE KEY UPDATE
                summary = new.summary,
                url = new.url,
                source_chat = new.source_chat,
                hit_count = bot_sticker.hit_count + 1,
                last_seen = NOW()
            """)
    void upsertFromEvent(@Param("fileKey") String fileKey, @Param("summary") String summary,
                         @Param("url") String url, @Param("sourceChat") String sourceChat);

    /**
     * 新鲜窗口内的表情（rkey 有有效期，过旧直链大概率已失效，不进候选池）
     */
    @Select("""
            SELECT * FROM bot_sticker
            WHERE last_seen >= #{since}
            ORDER BY last_seen DESC
            LIMIT 100
            """)
    List<BotStickerEntity> selectFresh(@Param("since") LocalDateTime since);
}
