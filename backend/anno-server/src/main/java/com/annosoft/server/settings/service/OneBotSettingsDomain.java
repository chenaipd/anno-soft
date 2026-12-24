package com.annosoft.server.settings.service;

import com.annosoft.server.settings.model.FieldMeta;
import com.annosoft.server.settings.model.OneBotSettings;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.annosoft.server.settings.model.FieldMeta.Type.BOOL;
import static com.annosoft.server.settings.model.FieldMeta.Type.ENUM;
import static com.annosoft.server.settings.model.FieldMeta.Type.SECRET;
import static com.annosoft.server.settings.model.FieldMeta.Type.TEXT;

/**
 * OneBot 连接域：starter 启动期装配 RestClient/验签，全部重启生效。
 * 两个 token 与协议端（NapCat / LLBot 等）的事件上报、HTTP 服务两处配置一一对应。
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
        return "OneBot 协议端（LLBot / NapCat 等）连接与私聊人格取用键；全部重启生效，token 留空保持原值";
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
                FieldMeta.of("report-token", "上报校验 token", SECRET, "与协议端事件上报的 token 一致；留空保持原值").needsRestart(),
                FieldMeta.of("api-token", "API 鉴权 token", SECRET, "与协议端 HTTP 服务的 token 一致；留空保持原值").needsRestart(),
                FieldMeta.of("api-base-url", "OneBot API 地址", TEXT, "send_group_msg 等动作的 HTTP 根地址").needsRestart(),
                FieldMeta.of("report-reply", "上报应答体", ENUM, "json-empty=200 回 {}（NapCat）；no-content=204 空体（LLBot 跳过快速操作解析）")
                        .options("json-empty", "no-content").needsRestart(),
                FieldMeta.of("chat-preset-key", "私聊人格预设", TEXT, "bot_ai_preset.preset_key，每次调用实时查库；键本身启动期绑定").needsRestart());
    }
}