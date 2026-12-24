package com.annosoft.onebot.event;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 入站 raw_message 的 CQ 码规范化（纯函数，无状态）：把各 OneBot 11 协议端的方言差异
 * 收敛成统一形态，下游消费方（触发判定 / 表情收集 / 视觉 / 上下文渲染）只认标准参数名。
 * <p>
 * 已归一化的方言（实测来源）：
 * <ul>
 *   <li>LLBot 图片段用驼峰 {@code subType} → 统一为 {@code sub_type}；</li>
 *   <li>LLBot 的 at 段带 {@code name=} 参数（{@code [CQ:at,qq=123,name=xx]}）→ 只留 {@code qq}，
 *       消费方按 {@code [CQ:at,qq=<id>]} 精确匹配即可。</li>
 * </ul>
 * 新协议端接入时抓一条真实事件，把它的参数怪癖加进这里（配单测样本）即可，业务层不动。
 */
public final class OneBotCqNormalizer {

    /**
     * 匹配一个完整 CQ 段：group(1)=类型，group(2)=参数区（含前导逗号，可空）。
     * 文本里的字面 {@code [} 已被转义为 {@code &#91;}，不会误匹配。
     */
    private static final Pattern CQ_SEGMENT = Pattern.compile("\\[CQ:(\\w+)((?:,[^\\]]*)?)]");

    private OneBotCqNormalizer() {
    }

    public static String normalize(String rawMessage) {
        if (rawMessage == null || !rawMessage.contains("[CQ:")) {
            return rawMessage;
        }
        Matcher matcher = CQ_SEGMENT.matcher(rawMessage);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(sb, Matcher.quoteReplacement(
                    normalizeSegment(matcher.group(1), matcher.group(2))));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private static String normalizeSegment(String type, String paramPart) {
        if (paramPart == null || paramPart.isEmpty()) {
            return "[CQ:" + type + "]";
        }
        String[] pairs = paramPart.substring(1).split(",", -1);
        if ("at".equals(type)) {
            // at 段只保留 qq（去掉 name 等展示参数）；无 qq 的畸形段原样返回不猜
            for (String pair : pairs) {
                if (pair.startsWith("qq=")) {
                    return "[CQ:at," + pair + "]";
                }
            }
            return "[CQ:at" + paramPart + "]";
        }
        List<String> kept = new ArrayList<>(pairs.length);
        boolean changed = false;
        for (String pair : pairs) {
            int eq = pair.indexOf('=');
            if (eq > 0 && "subType".equals(pair.substring(0, eq))) {
                kept.add("sub_type=" + pair.substring(eq + 1));
                changed = true;
            } else {
                kept.add(pair);
            }
        }
        if (!changed) {
            return "[CQ:" + type + paramPart + "]";
        }
        StringBuilder sb = new StringBuilder("[CQ:").append(type);
        for (String pair : kept) {
            sb.append(',').append(pair);
        }
        return sb.append(']').toString();
    }
}
