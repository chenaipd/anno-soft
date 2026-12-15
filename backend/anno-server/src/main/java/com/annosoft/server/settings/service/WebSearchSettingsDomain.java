package com.annosoft.server.settings.service;

import com.annosoft.server.settings.model.FieldMeta;
import com.annosoft.websearch.config.AnnoWebSearchProperties;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.annosoft.server.settings.model.FieldMeta.Type.BOOL;
import static com.annosoft.server.settings.model.FieldMeta.Type.INT;

/**
 * 联网搜索域：starter 内装配客户端，全部重启生效。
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
        return "Bing 结果页解析，零成本无 key；全部重启生效";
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
                FieldMeta.of("enabled", "联网搜索开关", BOOL, "开启后群聊 AI 获得 webSearch 工具；Bean 装配需重启").needsRestart(),
                FieldMeta.of("max-results", "单次最大条数", INT, "太多烧 token，8 条实测够覆盖当天新闻").range(1, 20).needsRestart(),
                FieldMeta.of("timeout-millis", "请求超时（毫秒）", INT, "超时降级空结果不阻断回复").range(1000, 30000).needsRestart());
    }
}