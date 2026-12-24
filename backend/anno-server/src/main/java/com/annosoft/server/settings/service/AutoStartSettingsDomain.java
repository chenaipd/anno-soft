package com.annosoft.server.settings.service;

import com.annosoft.server.bot.autostart.config.BotAutoStartProperties;
import com.annosoft.server.settings.model.FieldMeta;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.annosoft.server.settings.model.FieldMeta.Type.BOOL;
import static com.annosoft.server.settings.model.FieldMeta.Type.INT;
import static com.annosoft.server.settings.model.FieldMeta.Type.TEXT;

/**
 * 外部应用自动拉起域：仅 ApplicationReadyEvent 消费，全部重启生效。
 * 协议端子项为通用进程描述：args/env 列表只在 yml 配（配置中心改不了），其余标量项可在线改。
 */
@Component
@Order(50)
public class AutoStartSettingsDomain implements SettingsDomain {

    @Override
    public String key() {
        return "bot.autostart";
    }

    @Override
    public String title() {
        return "自动拉起";
    }

    @Override
    public String description() {
        return "后端就绪后并行拉起 OneBot 协议端（LLBot/NapCat 等）与 GPT-SoVITS（幂等探测，存活即复用）；"
                + "协议端 args/env 仅在 yml 配置；全部重启生效";
    }

    @Override
    public String prefix() {
        return "anno.autostart";
    }

    @Override
    public Class<?> shape() {
        return BotAutoStartProperties.class;
    }

    @Override
    public List<FieldMeta> fields() {
        return List.of(
                FieldMeta.of("enabled", "自动拉起总开关", BOOL, "关闭后需手动启动协议端/GPT-SoVITS").needsRestart(),
                FieldMeta.of("bot.enabled", "拉起协议端", BOOL, "换机器/停用协议端时关掉").needsRestart(),
                FieldMeta.of("bot.command", "协议端启动命令", TEXT, "可执行文件/启动脚本绝对路径（LLBot CLI 的 LuckyLillia.sh；NapCat 回退模板见 yml 注释）").needsRestart(),
                FieldMeta.of("bot.pgrep-pattern", "进程探测特征", TEXT, "pgrep -f 特征，覆盖登录中/未监听端口窗口；空=仅按端口探测").needsRestart(),
                FieldMeta.of("bot.log-name", "启动日志名", TEXT, "落盘 data/autostart/<name>.log").needsRestart(),
                FieldMeta.of("bot.ready-timeout-seconds", "协议端就绪超时（秒）", INT, "API 可连 + get_login_info 确认登录；超时只告警不阻断后端").range(10, 600).needsRestart(),
                FieldMeta.of("gptsovits.enabled", "拉起 GPT-SoVITS", BOOL, "").needsRestart(),
                FieldMeta.of("gptsovits.python", "python 解释器", TEXT, "conda 环境 GPTSoVits 的绝对路径").needsRestart(),
                FieldMeta.of("gptsovits.base-dir", "SoVITS 仓库根目录", TEXT, "api_v2 内部有相对路径依赖，必须以仓库根为工作目录").needsRestart(),
                FieldMeta.of("gptsovits.host", "api_v2 监听地址", TEXT, "与语音 base-url 指向同一服务").needsRestart(),
                FieldMeta.of("gptsovits.port", "api_v2 监听端口", INT, "").range(1, 65535).needsRestart(),
                FieldMeta.of("gptsovits.config", "模型配置文件", TEXT, "相对仓库根，custom 段须为 mps/v2ProPlus 勿改回").needsRestart(),
                FieldMeta.of("gptsovits.ready-timeout-seconds", "SoVITS 就绪超时（秒）", INT, "模型加载实测 20~40s").range(10, 600).needsRestart());
    }
}