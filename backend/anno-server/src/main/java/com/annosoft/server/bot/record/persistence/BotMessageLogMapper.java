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

    @Select("""
            SELECT
                m.chat_id AS chat_id,
                MAX(m.message_time) AS last_time,
                COUNT(*) AS message_count,
                (SELECT x.content FROM bot_message_log x
                  WHERE x.session_type = 'group' AND x.chat_id = m.chat_id
                  ORDER BY x.message_time DESC, x.id DESC LIMIT 1) AS last_content,
                (SELECT x.direction FROM bot_message_log x
                  WHERE x.session_type = 'group' AND x.chat_id = m.chat_id
                  ORDER BY x.message_time DESC, x.id DESC LIMIT 1) AS last_direction,
                (SELECT x.status FROM bot_message_log x
                  WHERE x.session_type = 'group' AND x.chat_id = m.chat_id
                  ORDER BY x.message_time DESC, x.id DESC LIMIT 1) AS last_status
            FROM bot_message_log m
            WHERE m.session_type = 'group'
            GROUP BY m.chat_id
            ORDER BY last_time DESC
            LIMIT #{limit}
            """)
    List<Map<String, Object>> selectRecentGroupSummaries(@Param("limit") int limit);

    @Select("""
            SELECT * FROM bot_message_log
            WHERE session_type = 'group' AND chat_id = #{chatId}
            ORDER BY message_time DESC, id DESC
            LIMIT #{limit}
            """)
    List<BotMessageLogEntity> selectGroupHistory(@Param("chatId") long chatId, @Param("limit") int limit);

    @Select("""
            <script>
            SELECT
                COUNT(*) AS total,
                COALESCE(SUM(CASE WHEN direction = 'in' THEN 1 ELSE 0 END), 0) AS inbound,
                COALESCE(SUM(CASE WHEN direction = 'out' THEN 1 ELSE 0 END), 0) AS outbound,
                COUNT(DISTINCT DATE(message_time)) AS active_days,
                MIN(message_time) AS first_time,
                MAX(message_time) AS last_time
            FROM bot_message_log
            WHERE session_type = 'group' AND message_time &gt;= #{since}
            <if test="chatId != null"> AND chat_id = #{chatId}</if>
            </script>
            """)
    Map<String, Object> selectInsightSummary(@Param("chatId") Long chatId, @Param("since") LocalDateTime since);

    @Select("""
            <script>
            SELECT
                DATE_FORMAT(message_time, '%Y-%m-%d') AS day,
                COALESCE(SUM(CASE WHEN direction = 'in' THEN 1 ELSE 0 END), 0) AS inbound,
                COALESCE(SUM(CASE WHEN direction = 'out' THEN 1 ELSE 0 END), 0) AS outbound
            FROM bot_message_log
            WHERE session_type = 'group' AND message_time &gt;= #{since}
            <if test="chatId != null"> AND chat_id = #{chatId}</if>
            GROUP BY DATE_FORMAT(message_time, '%Y-%m-%d')
            ORDER BY day ASC
            </script>
            """)
    List<Map<String, Object>> selectInsightDaily(@Param("chatId") Long chatId, @Param("since") LocalDateTime since);

    @Select("""
            <script>
            SELECT
                WEEKDAY(message_time) AS weekday,
                HOUR(message_time) AS hour,
                COUNT(*) AS count
            FROM bot_message_log
            WHERE session_type = 'group' AND message_time &gt;= #{since}
            <if test="chatId != null"> AND chat_id = #{chatId}</if>
            GROUP BY WEEKDAY(message_time), HOUR(message_time)
            ORDER BY weekday ASC, hour ASC
            </script>
            """)
    List<Map<String, Object>> selectInsightHeatmap(@Param("chatId") Long chatId, @Param("since") LocalDateTime since);

    @Select("""
            <script>
            SELECT
                COALESCE(NULLIF(sender_nickname, ''), CONCAT('QQ ', sender_id)) AS name,
                COUNT(*) AS count
            FROM bot_message_log
            WHERE session_type = 'group' AND direction = 'in' AND message_time &gt;= #{since}
            <if test="chatId != null"> AND chat_id = #{chatId}</if>
            GROUP BY name
            ORDER BY count DESC
            LIMIT 10
            </script>
            """)
    List<Map<String, Object>> selectInsightTopSenders(@Param("chatId") Long chatId, @Param("since") LocalDateTime since);

    @Select("""
            <script>
            SELECT
                CASE
                    WHEN content LIKE '%[CQ:image%' THEN 'image'
                    WHEN content LIKE '%[CQ:record%' THEN 'record'
                    WHEN content LIKE '%[CQ:video%' THEN 'video'
                    WHEN content LIKE '%[CQ:face%' THEN 'face'
                    ELSE 'text'
                END AS content_type,
                COUNT(*) AS count
            FROM bot_message_log
            WHERE session_type = 'group' AND direction = 'in' AND message_time &gt;= #{since}
            <if test="chatId != null"> AND chat_id = #{chatId}</if>
            GROUP BY content_type
            </script>
            """)
    List<Map<String, Object>> selectInsightContentTypes(@Param("chatId") Long chatId, @Param("since") LocalDateTime since);

    @Select("""
            SELECT chat_id AS chat_id, COUNT(*) AS message_count
            FROM bot_message_log
            WHERE session_type = 'group'
            GROUP BY chat_id
            ORDER BY message_count DESC
            LIMIT 30
            """)
    List<Map<String, Object>> selectInsightGroups();
}
