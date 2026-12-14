package com.annosoft.server.bot.imagegen.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * AI 画图配置，前缀 anno.imagegen（record 构造器绑定，主类 @ConfigurationPropertiesScan 注册）。
 * 生图提供方按 provider 路由（改后重启生效），实现 {@link com.annosoft.server.bot.imagegen.service.BotImageGenProvider}
 * 接口的 bean 按 name() 匹配，两方配置并存互不干扰：
 * <ul>
 *   <li>local      = 本地占位图（BufferedImage 画 prompt 文字卡，零 API 零费用，联调/演示用）；</li>
 *   <li>qwen       = 百炼千问生图（qwen-image-3.0-pro，OpenAI 兼容 images 接口，按张计费，
 *                    key 只从环境变量 IMAGEGEN_API_KEY 注入）；</li>
 *   <li>日后接入其他图片/视频生成模型 = 新增实现类 + 配置项，触发/生成/补发管道不变。</li>
 * </ul>
 *
 * @param enabled            AI 画图总开关（false = 提示词不出现 [DRAW]，AI 不会输出画图标记，行为与从前一致）
 * @param provider           生图提供方：local / qwen（配置了但无对应实现 bean 时功能降级关闭，启动期 warn）
 * @param dailyLimitPerGroup 每群每日生成上限（张）：生图按张计费，超限当天静默不画（防刷防超支）
 * @param storeDir           占位图落盘目录（相对工作目录）：local 提供方的产物字节落这里便于查看
 * @param qwenBaseUrl        【qwen】OpenAI 兼容接口根地址（/v1/images/generations 拼在其后）；
 *                           也可换成 Token Plan 端点，但该套餐条款仅限 AI 编程工具使用，bot 后端调用违规
 * @param qwenModel          【qwen】模型 ID（qwen-image-3.0-pro / qwen-image-3.0 / qwen-image-2.1-pro 等）
 * @param qwenSize           【qwen】出图分辨率 宽x高（OpenAI 兼容模式用字母 x 分隔，512~2048）
 * @param timeoutMillis      生图 HTTP 超时（毫秒）：真实模型同步生成实测约 10~30s，留足余量
 */
@ConfigurationProperties(prefix = "anno.imagegen")
public record BotImageGenProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("local") String provider,
        @DefaultValue("10") int dailyLimitPerGroup,
        @DefaultValue("data/bot-images") String storeDir,
        @DefaultValue("https://dashscope.aliyuncs.com/compatible-mode") String qwenBaseUrl,
        @DefaultValue("qwen-image-3.0-pro") String qwenModel,
        @DefaultValue("1024x1024") String qwenSize,
        @DefaultValue("120000") int timeoutMillis) {
}
