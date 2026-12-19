package com.annosoft.server.bot.record.persistence;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** bot_message_log 表访问：写入只增不改，管理后台提供纯只读聚合与分页查询 */
@Mapper
public interface BotMessageLogMapper extends BaseMapper<BotMessageLogEntity> {

    @Select("""
            SELECT
                COUNT(*) AS total_messages,
                COALESCE(SUM(CASE WHEN direction = 'in' AND status = 'ok' THEN 1 ELSE 0 END), 0) AS inbound_ok,
                COALESCE(SUM(CASE WHEN direction = 'out' AND status = 'ok' THEN 1 ELSE 0 END), 0) AS outbound_ok,
                COALESCE(SUM(CASE WHEN direction = 'out' AND status = 'failed' THEN 1 ELSE 0 END), 0) AS outbound_failed,
                COALESCE(SUM(CASE WHEN status = 'limited' THEN 1 ELSE 0 END), 0) AS limited_count,
                COALESCE(SUM(CASE WHEN status = 'dry_run' THEN 1 ELSE 0 END), 0) AS dry_run_count,
                COALESCE(SUM(CASE WHEN image_desc IS NOT NULL AND image_desc <> '' THEN 1 ELSE 0 END), 0) AS vision_described_count,
                COALESCE(SUM(CASE WHEN session_type = 'group' THEN 1 ELSE 0 END), 0) AS group_messages,
                COALESCE(SUM(CASE WHEN session_type = 'private' THEN 1 ELSE 0 END), 0) AS private_messages
            FROM bot_message_log
            WHERE message_time >= #{since}
            """)
    Map<String, Object> selectSummarySince(@Param("since") LocalDateTime since);

    @Select("""
            SELECT
                DATE_FORMAT(message_time, '%Y-%m-%d') AS day,
                COALESCE(SUM(CASE WHEN direction = 'in' THEN 1 ELSE 0 END), 0) AS inbound,
                COALESCE(SUM(CASE WHEN direction = 'out' AND status = 'ok' THEN 1 ELSE 0 END), 0) AS outbound_ok,
                COALESCE(SUM(CASE WHEN direction = 'out' AND status = 'failed' THEN 1 ELSE 0 END), 0) AS outbound_failed
            FROM bot_message_log
            WHERE message_time >= #{since}
            GROUP BY DATE_FORMAT(message_time, '%Y-%m-%d')
            ORDER BY day ASC
            """)
    List<Map<String, Object>> selectDailyTrendSince(@Param("since") LocalDateTime since);

    @Select("""
            SELECT
                HOUR(message_time) AS hour,
                COUNT(*) AS count
            FROM bot_message_log
            WHERE message_time >= #{since}
            GROUP BY HOUR(message_time)
            ORDER BY hour ASC
            """)
    List<Map<String, Object>> selectHourlyDistributionSince(@Param("since") LocalDateTime since);

    @Select("""
            SELECT
                status,
                direction,
                COUNT(*) AS count
            FROM bot_message_log
            WHERE message_time >= #{since}
            GROUP BY status, direction
            ORDER BY count DESC
            """)
    List<Map<String, Object>> selectStatusBreakdownSince(@Param("since") LocalDateTime since);

    @Select("""
            SELECT
                session_type,
                COUNT(*) AS count
            FROM bot_message_log
            WHERE message_time >= #{since}
            GROUP BY session_type
            ORDER BY count DESC
            """)
    List<Map<String, Object>> selectSessionBreakdownSince(@Param("since") LocalDateTime since);
}
