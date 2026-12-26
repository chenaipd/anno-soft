package com.annosoft.onebot.client;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.annosoft.onebot.config.OneBotProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * OneBot 11 HTTP API 客户端（LLBot 等协议端通用）：同步 RestClient，POST JSON 调动作。
 * <p>
 * 动作应答统一为 {"status": "...", "retcode": 0, "data": ...}，retcode==0 即成功；
 * 失败只记日志不抛异常——消息投递失败不该打断业务流程（AI 回复已生成的场景下，
 * 抛异常只会让调用方多一层无意义的处理）。
 */
@Slf4j
public class OneBotClient {

    /** CQ 码（捕获类型名，如 image/record/forward） */
    private static final Pattern CQ_CODE = Pattern.compile("\\[CQ:(\\w+)[^\\]]*]");

    /** 非文本消息段的 AI 可读占位（不在表内的段直接删除） */
    private static final Map<String, String> SEG_PLACEHOLDER = Map.of(
            "image", "[图片]", "record", "[语音]", "video", "[视频]",
            "face", "[表情]", "forward", "[转发]");

    /** 转发内容最多取条数 / 单条截断长度（转发只进 AI 上下文与日志，防爆 token） */
    private static final int MAX_NODES = 10;
    private static final int MAX_NODE_TEXT = 100;

    private final RestClient restClient;

    public OneBotClient(OneBotProperties properties) {
        RestClient.Builder builder = RestClient.builder().baseUrl(properties.apiBaseUrl());
        if (!properties.apiToken().isBlank()) {
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + properties.apiToken());
        }
        this.restClient = builder.build();
    }

    /**
     * 发私聊消息（message 为 CQ 码字符串，纯文本可直接传）
     */
    public void sendPrivateMsg(long userId, String message) {
        post("/send_private_msg", Map.of("user_id", userId, "message", message), "私聊 userId=" + userId);
    }

    /**
     * 发群消息
     *
     * @return OneBot message_id（发送失败返回 null）
     */
    public Long sendGroupMsg(long groupId, String message) {
        return post("/send_group_msg", Map.of("group_id", groupId, "message", message), "群聊 groupId=" + groupId);
    }

    /**
     * 查询 bot 自身登录账号（get_login_info）：沙箱模拟 @ 与自识过滤用；协议端离线/异常返回 null
     */
    public Long getLoginInfo() {
        try {
            String respBody = restClient.post()
                    .uri("/get_login_info")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of())
                    .retrieve()
                    .body(String.class);
            JSONObject resp = JSONUtil.parseObj(respBody);
            if (resp.getInt("retcode", -1) != 0) {
                return null;
            }
            JSONObject data = resp.getJSONObject("data");
            return data == null ? null : data.getLong("user_id");
        } catch (Exception e) {
            log.debug("OneBot 动作异常: get_login_info -> {}", e.getMessage());
            return null;
        }
    }

    /**
     * 拉取合并转发消息内容（[CQ:forward,id=x] 占位码背后的真实记录）：
     * 返回每条子消息的「显示名: 文本」行，媒体/表情等非文本段转可读占位；
     * 最多 {@value MAX_NODES} 条、单条截断 {@value MAX_NODE_TEXT} 字。
     * 拉取失败返回空表（调用方按「读取失败」占位，不阻断回复流程）。
     *
     * @param messageId 转发资源 id（[CQ:forward,id=x] 里的 x，各家形态不同：数字串或 NTQQ resId 字符串，按字符串透传不解析）
     */
    public List<String> getForwardMsg(String messageId) {
        try {
            String respBody = restClient.post()
                    .uri("/get_forward_msg")
                    .contentType(MediaType.APPLICATION_JSON)
                    // message_id 必须传字符串：数字形态超过 JS Number 安全范围（2^53）时，
                    // Node 侧协议端（LLBot 等）JSON.parse 会精度丢失查不到消息；
                    // LLBot 的入参 schema 也只收字符串
                    .body(Map.of("message_id", messageId))
                    .retrieve()
                    .body(String.class);
            JSONObject resp = JSONUtil.parseObj(respBody);
            if (resp.getInt("retcode", -1) != 0) {
                log.warn("拉取合并转发失败: messageId={} -> {}", messageId, respBody);
                return List.of();
            }
            return extractNodes(resp.get("data"));
        } catch (Exception e) {
            log.error("拉取合并转发异常: messageId={}", messageId, e);
            return List.of();
        }
    }

    /**
     * 按图片 file 名重新解析下载地址：协议端用当前有效的 rkey 生成新 URL 返回。
     * 消息事件直链里的 rkey 有时效（协议端轮换，机器睡眠/轮换不及时时直链天生 400，
     * 2026-11-14 实测），下载方非 200 时用本动作换新鲜 URL 重试。
     * 入参超集（各家协议端各取所需、多余字段忽略）：
     * file_id/file 双写（新老版本兼容）；download=false（LLBot 的 get_image 默认会把
     * 文件落盘到临时目录且下载失败直接抛错，只要 url 不要文件）；失败返回 null
     */
    public String getImageUrl(String fileKey) {
        try {
            String respBody = restClient.post()
                    .uri("/get_image")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("file_id", fileKey, "file", fileKey, "download", false))
                    .retrieve()
                    .body(String.class);
            JSONObject resp = JSONUtil.parseObj(respBody);
            if (resp.getInt("retcode", -1) != 0) {
                log.warn("OneBot 动作失败: get_image fileKey={} -> {}", fileKey, respBody);
                return null;
            }
            JSONObject data = resp.getJSONObject("data");
            String url = data == null ? null : data.getStr("url");
            return url == null || url.isBlank() ? null : url;
        } catch (Exception e) {
            log.error("OneBot 动作异常: get_image fileKey={}", fileKey, e);
            return null;
        }
    }

    private Long post(String action, Map<String, Object> params, String desc) {
        try {
            String respBody = restClient.post()
                    .uri(action)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(params)
                    .retrieve()
                    .body(String.class);
            JSONObject resp = JSONUtil.parseObj(respBody);
            if (resp.getInt("retcode", -1) != 0) {
                log.warn("OneBot 动作失败: {} -> {}", desc, respBody);
                return null;
            }
            log.debug("OneBot 动作成功: {}", desc);
            JSONObject data = resp.getJSONObject("data");
            // message_id 允许为负：LLBot 的短 id 是 md5(cacheKey) 取有符号 int32（约一半概率为负），
            // OneBot 11 语义里 message_id 本就有符号；只有 data 缺失/无该字段才视为发送失败
            return data == null ? null : data.getLong("message_id");
        } catch (Exception e) {
            log.error("OneBot 动作异常: {}", desc, e);
            return null;
        }
    }

    /** 转发节点列表兼容两种 data 形态：{"messages":[...]} 与直接 [...] */
    private static List<String> extractNodes(Object data) {
        JSONArray nodes = null;
        if (data instanceof JSONObject obj) {
            nodes = obj.getJSONArray("messages");
        } else if (data instanceof JSONArray arr) {
            nodes = arr;
        }
        if (nodes == null) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        for (Object o : nodes) {
            if (lines.size() >= MAX_NODES) {
                lines.add("…（其余略）");
                break;
            }
            if (o instanceof JSONObject node) {
                String line = renderNode(node);
                if (!line.isBlank()) {
                    lines.add(line);
                }
            }
        }
        return lines;
    }

    /** 子消息渲染为「显示名: 文本」；无文本的节点（如纯表情占位失败）跳过 */
    private static String renderNode(JSONObject node) {
        String text = contentText(node.get("content"));
        if (text.isBlank()) {
            return "";
        }
        String name = senderName(node);
        String line = name.isBlank() ? text : name + ": " + text;
        return line.length() <= MAX_NODE_TEXT ? line : line.substring(0, MAX_NODE_TEXT) + "…";
    }

    /** 显示名：sender 对象（群名片优先）与平铺 nickname 字段两种结构都兼容 */
    private static String senderName(JSONObject node) {
        Object sender = node.get("sender");
        if (sender instanceof JSONObject s) {
            String card = s.getStr("card", "");
            return card.isBlank() ? s.getStr("nickname", "") : card;
        }
        return node.getStr("nickname", node.getStr("sender_nick", ""));
    }

    /** content 兼容字符串（CQ 码）与消息段数组两种形态 */
    private static String contentText(Object content) {
        if (content instanceof String s) {
            return cqToText(s);
        }
        if (content instanceof JSONArray arr) {
            StringBuilder sb = new StringBuilder();
            for (Object o : arr) {
                if (!(o instanceof JSONObject seg)) {
                    continue;
                }
                if ("text".equals(seg.getStr("type", ""))) {
                    JSONObject data = seg.getJSONObject("data");
                    if (data != null) {
                        sb.append(data.getStr("text", ""));
                    }
                } else {
                    String placeholder = SEG_PLACEHOLDER.get(seg.getStr("type", ""));
                    if (placeholder != null) {
                        sb.append(placeholder);
                    }
                }
            }
            return sb.toString().trim();
        }
        return "";
    }

    /** CQ 码字符串 → 可读占位文本（[CQ:image,...] → [图片]，无占位的段删除） */
    private static String cqToText(String cq) {
        Matcher matcher = CQ_CODE.matcher(cq);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(sb, Matcher.quoteReplacement(SEG_PLACEHOLDER.getOrDefault(matcher.group(1), "")));
        }
        matcher.appendTail(sb);
        return sb.toString().trim();
    }
}
