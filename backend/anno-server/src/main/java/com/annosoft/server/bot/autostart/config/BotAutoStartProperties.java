package com.annosoft.server.bot.autostart.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 外部应用自动拉起配置，前缀 anno.autostart（record 构造器绑定，主类 @ConfigurationPropertiesScan 注册）。
 * 后端完全就绪（ApplicationReadyEvent）后后台并行拉起 NapCat（QQ 机器人协议端）与 GPT-SoVITS（日语 TTS）：
 * 先探测目标服务已在运行则跳过（幂等，后端反复重启不叠加进程）；拉起的子进程不随后端退出而关闭
 * （2026-11-16 拍板），下次启动探测到存活直接复用——GPT-SoVITS 模型加载实测 20~40s，避免每次重启重等。
 *
 * @param enabled   自动拉起总开关
 * @param napcat    NapCat/QQ 子项（命令、bot QQ 号、就绪超时；探测地址与 token 复用 anno.onebot
 *                  的 api-base-url / api-token，不在此重复配置）
 * @param gptsovits GPT-SoVITS 子项（conda python、仓库根目录、api_v2 监听地址、就绪超时）
 */
@ConfigurationProperties(prefix = "anno.autostart")
public record BotAutoStartProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue NapCat napcat,
        @DefaultValue GptSoVits gptsovits) {

    /**
     * @param enabled            是否拉起 NapCat（换机器没装 QQ/NapCat 时关掉）
     * @param command            QQ 可执行文件路径（NapCat Framework/Shell 注入随 QQ 启动加载）
     * @param qqNumber           bot 的 QQ 号（--q 参数，配合已缓存登录态免扫码自动登录；缺失则启动即失败）
     * @param readyTimeoutSeconds 就绪等待超时（秒）：OneBot API 端口可连 + get_login_info 确认登录；
     *                            超时只告警不影响后端（QQ 可能停在扫码界面等人工登录）
     */
    public record NapCat(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("/Applications/QQ.app/Contents/MacOS/QQ") String command,
            @DefaultValue("0") long qqNumber,
            @DefaultValue("60") int readyTimeoutSeconds) {
    }

    /**
     * @param enabled            是否拉起 GPT-SoVITS
     * @param python             api_v2 专用 python 解释器绝对路径（conda 环境 GPTSoVits）
     * @param baseDir            GPT-SoVITS 仓库根目录——必须，api_v2 内部有相对路径依赖
     * @param host               api_v2 监听地址
     * @param port               api_v2 监听端口（与 anno.voice.base-url 指向同一服务）
     * @param config             模型配置文件（相对仓库根，custom 段须为 mps/v2ProPlus 勿改回）
     * @param readyTimeoutSeconds 就绪等待超时（秒）：GET /docs 返回 200 即就绪（模型加载实测 20~40s）
     */
    public record GptSoVits(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("python3") String python,
            @DefaultValue("") String baseDir,
            @DefaultValue("127.0.0.1") String host,
            @DefaultValue("9880") int port,
            @DefaultValue("GPT_SoVITS/configs/tts_infer.yaml") String config,
            @DefaultValue("90") int readyTimeoutSeconds) {
    }

    /**
     * 开启自动拉起时的启动期校验（fail-fast）：NapCat 子项开启时必须指定 bot QQ 号，
     * 否则拉起命令不完整——与 BotVoiceProperties.validate 同一套约定
     */
    public void validate() {
        if (!enabled || !napcat.enabled()) {
            return;
        }
        if (napcat.qqNumber() <= 0) {
            throw new IllegalStateException(
                    "anno.autostart.napcat.qq-number 需要配置为 bot 的 QQ 号（拉起 QQ 时作为 -q 参数自动登录）");
        }
    }
}
