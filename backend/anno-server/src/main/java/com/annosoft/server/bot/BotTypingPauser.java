package com.annosoft.server.bot;

import java.util.concurrent.ThreadLocalRandom;

/**
 * 回复发送前的打字延迟模拟（活人感：真人不会瞬发）。
 * 纯静态工具：公式无状态无依赖；dry-run 由调用方自行跳过（调试要快迭代），
 * 私聊不调用（助手定位，快速响应是优点）。
 * <p>
 * 公式 = 起手 0.8~1.5s（读消息+组织语言）+ 字数 × 50~120ms（整条回复单一随机速度，
 * 比逐字抖动更像真人节奏），上限 12s 封顶。虚拟线程上阻塞无代价；
 * 线程中断（停机）时立即返回并恢复中断标记，不吞。
 */
public final class BotTypingPauser {

    private BotTypingPauser() {
    }

    /** 文字回复的打字延迟（按内容长度） */
    public static void beforeText(String text) {
        int chars = text == null ? 0 : text.length();
        long base = 800 + ThreadLocalRandom.current().nextLong(700);
        long perChar = 50 + ThreadLocalRandom.current().nextLong(70);
        sleep(Math.min(base + chars * perChar, 12_000));
    }

    /** 表情补发的间隔延迟（文字发出后翻表情包的时间） */
    public static void beforeSticker() {
        sleep(1_000 + ThreadLocalRandom.current().nextLong(2_000));
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
