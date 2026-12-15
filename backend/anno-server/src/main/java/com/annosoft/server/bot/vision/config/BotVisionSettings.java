package com.annosoft.server.bot.vision.config;

import com.annosoft.server.settings.model.FieldMeta;
import com.annosoft.server.settings.service.SettingsDomain;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.annosoft.server.settings.model.FieldMeta.Type.BOOL;
import static com.annosoft.server.settings.model.FieldMeta.Type.TEXT;

/**
 * 图像理解配置持有器：model 每次转述按请求覆盖，热生效；enabled 挂 Bean 装配需重启。
 */
@Component
@Order(40)
public class BotVisionSettings implements SettingsDomain {

    private volatile BotVisionProperties current;

    public BotVisionSettings(BotVisionProperties props) {
        this.current = props;
    }

    public BotVisionProperties current() {
        return current;
    }

    @Override
    public void refresh(Object merged) {
        this.current = (BotVisionProperties) merged;
    }

    @Override
    public String key() {
        return "bot.vision";
    }

    @Override
    public String title() {
        return "图像理解";
    }

    @Override
    public String description() {
        return "群图片异步转述进上下文；模型名保存即生效，开关需重启";
    }

    @Override
    public String prefix() {
        return "anno.vision";
    }

    @Override
    public Class<?> shape() {
        return BotVisionProperties.class;
    }

    @Override
    public List<FieldMeta> fields() {
        return List.of(
                FieldMeta.of("enabled", "图像理解开关", BOOL, "关闭后上下文图片退 [图片] 占位；Bean 装配需重启").needsRestart(),
                FieldMeta.of("model", "视觉模型", TEXT, "独立于主对话模型，需支持图片输入（如 deepseek-flash）"));
    }
}