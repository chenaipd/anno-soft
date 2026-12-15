package com.annosoft.server.settings.service;

import com.annosoft.server.bot.autostart.config.BotAutoStartProperties;
import com.annosoft.server.settings.model.FieldMeta;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.annosoft.server.settings.model.FieldMeta.Type.BOOL;
import static com.annosoft.server.settings.model.FieldMeta.Type.INT;
import static com.annosoft.server.settings.model.FieldMeta.Type.LONG;
import static com.annosoft.server.settings.model.FieldMeta.Type.TEXT;

/**
 * 外部应用自动拉起域：仅 ApplicationReadyEvent 消费，全部重启生效。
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
        return "后端就绪后并行拉起 NapCat 与 GPT-SoVITS（幂等探测，存活即复用）；全部重启生效";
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
                FieldMeta.of("enabled", "自动拉起总开关", BOOL, "关闭后需手动启动 NapCat/GPT-SoVITS").needsRestart(),
                FieldMeta.of("napcat.enabled", "拉起 NapCat", BOOL, "换机器没装 QQ/NapCat 时关掉").needsRestart(),
                FieldMeta.of("napcat.command", "QQ 可执行文件", TEXT, "NapCat 注入随 QQ 启动加载（单进程模式）").needsRestart(),
                FieldMeta.of("napcat.qq-number", "bot QQ 号", LONG, "--q 参数免扫码自动登录，0=未配置").needsRestart(),
                FieldMeta.of("napcat.ready-timeout-seconds", "NapCat 就绪超时（秒）", INT, "超时只告警不阻断后端").range(10, 600).needsRestart(),
                FieldMeta.of("gptsovits.enabled", "拉起 GPT-SoVITS", BOOL, "").needsRestart(),
                FieldMeta.of("gptsovits.python", "python 解释器", TEXT, "conda 环境 GPTSoVits 的绝对路径").needsRestart(),
                FieldMeta.of("gptsovits.base-dir", "SoVITS 仓库根目录", TEXT, "api_v2 内部有相对路径依赖，必须以仓库根为工作目录").needsRestart(),
                FieldMeta.of("gptsovits.host", "api_v2 监听地址", TEXT, "与语音 base-url 指向同一服务").needsRestart(),
                FieldMeta.of("gptsovits.port", "api_v2 监听端口", INT, "").range(1, 65535).needsRestart(),
                FieldMeta.of("gptsovits.config", "模型配置文件", TEXT, "相对仓库根，custom 段须为 mps/v2ProPlus 勿改回").needsRestart(),
                FieldMeta.of("gptsovits.ready-timeout-seconds", "SoVITS 就绪超时（秒）", INT, "模型加载实测 20~40s").range(10, 600).needsRestart());
    }
}