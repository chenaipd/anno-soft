package com.annosoft.server.bot.imagegen.config;

import com.annosoft.server.settings.model.FieldMeta;
import com.annosoft.server.settings.service.SettingsDomain;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.annosoft.server.settings.model.FieldMeta.Type.BOOL;
import static com.annosoft.server.settings.model.FieldMeta.Type.ENUM;
import static com.annosoft.server.settings.model.FieldMeta.Type.INT;
import static com.annosoft.server.settings.model.FieldMeta.Type.TEXT;

/**
 * AI 画图配置持有器：每日限额/落盘目录/qwen 参数每次生成实时读，热生效；
 * enabled 挂 Bean 装配、provider 构造期按 name 匹配实现，需重启。
 */
@Component
@Order(30)
public class BotImageGenSettings implements SettingsDomain {

    private volatile BotImageGenProperties current;

    public BotImageGenSettings(BotImageGenProperties props) {
        this.current = props;
    }

    public BotImageGenProperties current() {
        return current;
    }

    @Override
    public void refresh(Object merged) {
        this.current = (BotImageGenProperties) merged;
    }

    @Override
    public String key() {
        return "bot.imagegen";
    }

    @Override
    public String title() {
        return "AI 画图";
    }

    @Override
    public String description() {
        return "[DRAW:描述] 标记生图补发；开关与提供方切换需重启，限额等保存即生效";
    }

    @Override
    public String prefix() {
        return "anno.imagegen";
    }

    @Override
    public Class<?> shape() {
        return BotImageGenProperties.class;
    }

    @Override
    public List<FieldMeta> fields() {
        return List.of(
                FieldMeta.of("enabled", "画图总开关", BOOL, "关闭后提示词不出现 [DRAW]；Bean 装配需重启").needsRestart(),
                FieldMeta.of("provider", "生图提供方", ENUM, "local=本地占位图零费用；qwen=百炼千问（key 走环境变量 IMAGEGEN_API_KEY）；构造期匹配需重启")
                        .options("local", "qwen").needsRestart(),
                FieldMeta.of("daily-limit-per-group", "每群每日上限（张）", INT, "生图按张计费，超限当天静默不画").range(0, 100),
                FieldMeta.of("store-dir", "占位图落盘目录", TEXT, "相对工作目录，local 提供方产物落这里"),
                FieldMeta.of("qwen-base-url", "千问接口地址", TEXT, "OpenAI 兼容根地址，/v1/images/generations 拼在其后"),
                FieldMeta.of("qwen-model", "千问模型", TEXT, "qwen-image-3.0-pro / qwen-image-3.0 等"),
                FieldMeta.of("qwen-size", "出图分辨率", TEXT, "宽x高（字母 x 分隔，512~2048）"),
                FieldMeta.of("timeout-millis", "生图超时（毫秒）", INT, "真实模型同步生成约 10~30s").range(5000, 600000));
    }
}