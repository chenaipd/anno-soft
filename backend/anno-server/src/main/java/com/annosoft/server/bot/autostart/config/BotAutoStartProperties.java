package com.annosoft.server.bot.autostart.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * 外部应用自动拉起配置，前缀 anno.autostart（record 构造器绑定，主类 @ConfigurationPropertiesScan 注册）。
 * 后端完全就绪（ApplicationReadyEvent）后后台并行拉起 OneBot 协议端与 GPT-SoVITS（日语 TTS）：
 * 先探测目标服务已在运行则跳过（幂等，后端反复重启不叠加进程）；拉起的子进程不随后端退出而关闭
 * （2026-11-16 拍板），下次启动探测到存活直接复用——GPT-SoVITS 模型加载实测 20~40s，避免每次重启重等。
 * <p>
 * 协议端（bot 子项）是通用进程描述（command/args/env）：换协议端只改配置不改代码——
 * 当前配置为 LLBot CLI direct 模式（纯协议，不启动/不注入官方 QQ 客户端）；NapCat 单进程注入的
 * 应急回退模板保留在 application.yml 注释里。
 *
 * @param enabled   自动拉起总开关
 * @param bot       OneBot 协议端子项（通用进程描述；探测地址与 token 复用 anno.onebot
 *                  的 api-base-url / api-token，不在此重复配置）
 * @param gptsovits GPT-SoVITS 子项（conda python、仓库根目录、api_v2 监听地址、就绪超时）
 */
@ConfigurationProperties(prefix = "anno.autostart")
public record BotAutoStartProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue Bot bot,
        @DefaultValue GptSoVits gptsovits) {

    /**
     * OneBot 协议端进程描述。
     *
     * @param enabled             是否拉起协议端（换机器/停用协议端时关掉）
     * @param command             可执行文件或启动脚本绝对路径（如 LLBot CLI 解压目录下的 LuckyLillia.sh）
     * @param args                启动参数逐项传入（yml 列表，支持 ${ENV:} 占位符）
     * @param env                 附加环境变量，每项 "KEY=VALUE"（其余继承后端进程环境）
     * @param pgrepPattern        进程存活兜底探测特征（pgrep -f，覆盖「登录中/尚未监听端口」窗口）；空=不探测
     * @param logName             启动日志文件名（data/autostart/&lt;name&gt;.log）
     * @param readyTimeoutSeconds 就绪等待超时（秒）：OneBot API 端口可连 + get_login_info 确认登录；
     *                            超时只告警不影响后端（协议端可能停在扫码界面等人工登录）
     */
    public record Bot(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("") String command,
            @DefaultValue("") List<String> args,
            @DefaultValue("") List<String> env,
            @DefaultValue("") String pgrepPattern,
            @DefaultValue("bot") String logName,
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
     * 开启自动拉起时的启动期校验（fail-fast）：协议端子项开启时必须指定启动命令，
     * 否则拉起无从执行——与 BotVoiceProperties.validate 同一套约定
     */
    public void validate() {
        if (!enabled || !bot.enabled()) {
            return;
        }
        if (bot.command().isBlank()) {
            throw new IllegalStateException(
                    "anno.autostart.bot.command 需要配置为协议端可执行文件/启动脚本的绝对路径"
                            + "（LLBot CLI 解压目录的 LuckyLillia.sh；NapCat 回退模板见 application.yml 注释）");
        }
    }
}
