package com.annosoft.server.bot.imagegen.service;

/**
 * 生图提供方契约：把画面描述生成一张图片。
 * 实现按 anno.imagegen.provider 路由（local / qwen…），由 {@link BotImageGenService} 按名字选配调用。
 * 失败一律返回 null（不抛异常），调用方只落库失败，不影响已发出的文字回复。
 * <p>
 * 视频生成（耗时分钟级、异步任务轮询、输出形态不同）日后单独立接口，
 * 复用同一套触发/补发管道，不过早合并抽象。
 */
public interface BotImageGenProvider {

    /**
     * 提供方名（与 anno.imagegen.provider 值一致，路由与日志观测用）
     */
    String name();

    /**
     * 按描述生成一张图片（10~30s 级阻塞 IO，调用方在独立虚拟线程上）。
     *
     * @param prompt 画面描述（AI 在 [DRAW:描述] 标记里给出，中英文由实现自行处理）
     * @return 生成结果（url 与 bytes 二选一）；失败返回 null
     */
    ImageResult generate(String prompt);

    /**
     * 生成结果：url = 带时效签名的直链（发送直用，qwen 侧 24h 失效）；
     * bytes = 本地字节（发送转 base64://，QQ.app 沙箱读不了项目目录，同表情库口径）
     */
    record ImageResult(String url, byte[] bytes, String fileExt) {
    }
}
