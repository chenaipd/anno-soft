package com.annosoft.server.settings.service;

import com.annosoft.server.settings.model.FieldMeta;
import com.annosoft.server.settings.model.OneBotSettings;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.annosoft.server.settings.model.FieldMeta.Type.BOOL;
import static com.annosoft.server.settings.model.FieldMeta.Type.SECRET;
import static com.annosoft.server.settings.model.FieldMeta.Type.TEXT;

/**
 * OneBot 连接域：starter 启动期装配 RestClient/验签，全部重启生效。
 * 两个 token 与 NapCat WebUI 两处配置一一对应（上报/HTTP 服务器各自独立）。
 */
@Component
@Order(60)
public class OneBotSettingsDomain implements SettingsDomain {

    @Override
    public String key() {
        return "onebot";
    }

    @Override
    public String title() {
        return "OneBot 连接";
    }

    @Override
    public String description() {
        return "NapCat 协议端连接与私聊人格取用键；全部重启生效，token 留空保持原值";
    }

    @Override
    public String prefix() {
        return "anno.onebot";
    }

    @Override
    public Class<?> shape() {
        return OneBotSettings.class;
    }

    @Override
    public List<FieldMeta> fields() {
        return List.of(
                FieldMeta.of("enabled", "QQ 机器人开关", BOOL, "事件接收 + 发送客户端；Bean 装配需重启").needsRestart(),
                FieldMeta.of("report-token", "上报校验 token", SECRET, "与 NapCat「HTTP 客户端」项一致；留空保持原值").needsRestart(),
                FieldMeta.of("api-token", "API 鉴权 token", SECRET, "与 NapCat「HTTP 服务器」项一致；留空保持原值").needsRestart(),
                FieldMeta.of("api-base-url", "NapCat API 地址", TEXT, "send_group_msg 等动作的 HTTP 根地址").needsRestart(),
                FieldMeta.of("chat-preset-key", "私聊人格预设", TEXT, "bot_ai_preset.preset_key，每次调用实时查库；键本身启动期绑定").needsRestart());
    }
}