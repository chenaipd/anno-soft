package com.annosoft.server.bot.record.service;

import com.annosoft.onebot.event.OneBotEvent;
import com.annosoft.server.bot.live.BotLiveHub;
import com.annosoft.server.bot.live.BotLiveMessageVO;
import com.annosoft.server.bot.record.persistence.BotMessageLogEntity;
import com.annosoft.server.bot.record.persistence.BotMessageLogMapper;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * bot 消息落库记录器：收/发全量写 {@code bot_message_log}。
 * <p>
 * 落库异常只记日志不外抛——消息可追溯是锦上添花，不能因为它阻断 AI 回复主链路
 * （否则 MySQL 故障时机器人直接失聪）。direction/status 取值见 {@link BotMessageLogEntity} 注释。
 */
@Slf4j
@Component
public class BotMessageRecorder {

    public static final String STATUS_OK = "ok";
    public static final String STATUS_LIMITED = "limited";
    public static final String STATUS_FAILED = "failed";
    public static final String STATUS_DRY_RUN = "dry_run";

    /**
     * CQ media 段的 url 参数（协议端写入的直链：image=图片/GIF、record=语音、video=视频）。
     * CQ 码值内不会出现裸逗号（编码为 &amp;#44;），所以 url 值以第一个逗号或段尾 ] 结束；
     * url= 之后可能还有其他参数（实测 url= 后常跟 file_size 等参数），[^]]*] 吃掉段内剩余参数再闭合
     */
    private static final Pattern CQ_MEDIA_URL =
            Pattern.compile("\\[CQ:(image|record|video),[^]]*?url=([^,\\]]+)[^]]*]");

    private final BotMessageLogMapper mapper;
    private final BotLiveHub liveHub;

    public BotMessageRecorder(BotMessageLogMapper mapper, BotLiveHub liveHub) {
        this.mapper = mapper;
        this.liveHub = liveHub;
    }

    /**
     * 收到的私聊消息（status: ok / limited）。text 为可读文本：合并转发已拉取展开，
     * 其余为 raw_message 原样（媒体提取、直链记录不受影响）
     */
    public void recordPrivateIn(OneBotEvent.PrivateMessage event, String text, String status) {
        insert(event.selfId(), "private", event.userId(), event.userId(),
                event.sender().displayName(), "in", status, text, event.messageId(), epoch(event.time()));
    }

    /**
     * 收到的群聊消息（text 为可读文本：合并转发已拉取展开）
     *
     * @return bot_message_log 自增 id（落库失败返回 null），供决策追踪关联
     */
    public Long recordGroupIn(OneBotEvent.GroupMessage event, String text) {
        return insert(event.selfId(), "group", event.groupId(), event.userId(),
                event.sender().displayName(), "in", "ok", text, event.messageId(), epoch(event.time()));
    }

    /** 发出的私聊回复（status: ok / failed——failed 表示 AI 失败后发的兜底文案）；消息时间 = 发送时刻 */
    public void recordPrivateOut(long chatId, String content, String status) {
        insert(chatId, "private", chatId, chatId, "", "out", status, content, 0, LocalDateTime.now());
    }

    /** 发出的群聊回复；messageId 为 OneBot 返回的真实消息 id（发送失败记 0），供 reply 触发追溯 */
    public void recordGroupOut(long selfId, long groupId, String content, long messageId, String status) {
        insert(selfId, "group", groupId, selfId, "", "out", status, content, messageId, LocalDateTime.now());
    }

    private Long insert(long selfId, String sessionType, long chatId, long senderId,
                        String nickname, String direction, String status, String content, long messageId,
                        LocalDateTime messageTime) {
        try {
            BotMessageLogEntity entity = new BotMessageLogEntity();
            entity.setSessionType(sessionType);
            entity.setChatId(chatId);
            entity.setSenderId(senderId);
            entity.setSenderNickname(nickname);
            entity.setDirection(direction);
            entity.setStatus(status);
            entity.setContent(content);
            entity.setMediaUrls(extractMediaUrls(content));
            entity.setMessageId(messageId);
            entity.setMessageTime(messageTime);
            entity.setCreateTime(LocalDateTime.now());
            mapper.insert(entity);
            liveHub.publishMessage(BotLiveMessageVO.from(entity));
            return entity.getId();
        } catch (Exception e) {
            log.error("bot 消息落库失败: sessionType={}, chatId={}, direction={}, status={}",
                    sessionType, chatId, direction, status, e);
            return null;
        }
    }

    /** OneBot 事件 time（Unix 秒）→ 本地时区时间 */
    private static LocalDateTime epoch(long unixSeconds) {
        return LocalDateTime.ofInstant(Instant.ofEpochSecond(unixSeconds), ZoneId.systemDefault());
    }

    /**
     * 提取消息里全部媒体（图片/GIF、语音、视频）直链，JSON 对象数组 [{"type","url"}]；无媒体返回 null。
     * AI 链路不消费它（AI 只看到 CQ 码文本），仅落库供追溯
     */
    private static String extractMediaUrls(String content) {
        if (content == null || !(content.contains("[CQ:image") || content.contains("[CQ:record")
                || content.contains("[CQ:video"))) {
            return null;
        }
        Matcher matcher = CQ_MEDIA_URL.matcher(content);
        List<cn.hutool.json.JSONObject> medias = new ArrayList<>();
        while (matcher.find()) {
            medias.add(JSONUtil.createObj()
                    .set("type", matcher.group(1))
                    .set("url", unescapeCq(matcher.group(2))));
        }
        return medias.isEmpty() ? null : JSONUtil.toJsonStr(medias);
    }

    /**
     * CQ 码反转义（OneBot 11 规则：&amp;/&#44;/&#91;/&#93;）。必须数字转义在前、&amp; 最后——
     * QQ 图床 URL 必带查询参数，& 会被转义成 &amp;，不还原就是坏链接
     */
    private static String unescapeCq(String value) {
        return value.replace("&#93;", "]")
                .replace("&#91;", "[")
                .replace("&#44;", ",")
                .replace("&amp;", "&");
    }
}
