package com.annosoft.server.settings.service;

import com.annosoft.server.settings.model.FieldMeta;
import com.annosoft.websearch.config.AnnoWebSearchProperties;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.annosoft.server.settings.model.FieldMeta.Type.BOOL;
import static com.annosoft.server.settings.model.FieldMeta.Type.ENUM;
import static com.annosoft.server.settings.model.FieldMeta.Type.INT;
import static com.annosoft.server.settings.model.FieldMeta.Type.SECRET;
import static com.annosoft.server.settings.model.FieldMeta.Type.TEXT;

/**
 * 联网搜索域：starter 内按 provider 装配客户端，全部重启生效。
 */
@Component
@Order(70)
public class WebSearchSettingsDomain implements SettingsDomain {

    @Override
    public String key() {
        return "websearch";
    }

    @Override
    public String title() {
        return "联网搜索";
    }

    @Override
    public String description() {
        return "默认 DeepSeek 自研搜索（5元/千次成功请求，国内直连、结果稳定），可切 Bing 页面解析免费兜底；全部重启生效，key 留空保持原值";
    }

    @Override
    public String prefix() {
        return "anno.websearch";
    }

    @Override
    public Class<?> shape() {
        return AnnoWebSearchProperties.class;
    }

    @Override
    public List<FieldMeta> fields() {
        return List.of(
                FieldMeta.of("enabled", "联网搜索开关", BOOL, "开启后群聊/私聊 AI 获得 webSearch 工具；Bean 装配需重启").needsRestart(),
                FieldMeta.of("provider", "搜索提供方", ENUM, "deepseek=自研搜索 API（推荐，需 key）；bing=结果页解析（免费无 key，难查询易被降级）").options("deepseek", "bing").needsRestart(),
                FieldMeta.of("max-results", "单次最大条数", INT, "太多烧 token，8 条够覆盖").range(1, 20).needsRestart(),
                FieldMeta.of("timeout-millis", "请求超时（毫秒）", INT, "超时降级空结果不阻断回复").range(1000, 30000).needsRestart(),
                FieldMeta.of("base-url", "DeepSeek 端点", TEXT, "拼 /v1/tools/search；默认 https://api.deepseek.com，provider=bing 时不用").needsRestart(),
                FieldMeta.of("api-key", "DeepSeek API Key", SECRET, "留空保持原值；与聊天复用环境变量 AI_API_KEY，provider=bing 时不用").needsRestart(),
                FieldMeta.of("need-content", "索取网页正文", BOOL, "默认关用长摘要喂模型省 token；开后正文优先（答案藏在正文深处时用，token 更大）").needsRestart());
    }
}