package com.annosoft.server.settings.service;

import com.annosoft.common.exception.BusinessException;
import com.annosoft.common.result.ErrorCode;
import com.annosoft.server.settings.config.SysConfigEnvironmentPostProcessor;
import com.annosoft.server.settings.model.FieldMeta;
import com.annosoft.server.settings.persistence.SysConfigEntity;
import com.annosoft.server.settings.persistence.SysConfigMapper;
import com.annosoft.server.settings.vo.SettingsSaveVO;
import com.annosoft.server.settings.vo.SettingsSchemaVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * 配置中心引擎：sys_config（DB）覆盖 yml 默认值的二级配置源。
 * <ul>
 *   <li>取值统一走 Spring Binder（与启动期装配同一套机制）：pristine = 剔除 EPP 覆盖源后的
 *       yml/env 默认；saved = pristine + DB 覆盖；effective = 当前 Environment（启动期真值）；</li>
 *   <li>保存：校验 → 落库 → 更新内存覆盖 → 重建合并值 → 热域持有器原子替换（下一条消息即用新值）；
 *       重启域只落库，重启后经 EPP 生效，结果里列出需重启字段；</li>
 *   <li>密钥字段读回掩码、保存留空保持原值；重置 = 删域覆盖行回到 yml。</li>
 * </ul>
 * 单实例部署，内存覆盖即权威，无需跨节点失效广播。
 */
@Slf4j
@Service
@ConditionalOnProperty(prefix = "anno.mybatis", name = "enabled", havingValue = "true")
public class SysConfigService {

    private final ConfigurableEnvironment environment;
    private final SysConfigMapper mapper;
    private final List<SettingsDomain> domains;

    /**
     * DB 覆盖 JSON 读写（纯字符串 Map，自建实例不依赖容器 Jackson 装配）
     */
    private final ObjectMapper json = new ObjectMapper();

    /**
     * record ↔ kebab-case Map（与 yml 键同形），用于 schema 展示与变更比对
     */
    private final ObjectMapper kebab = new ObjectMapper()
            .setPropertyNamingStrategy(PropertyNamingStrategies.KEBAB_CASE);

    /**
     * 域键 → DB 覆盖（完整属性键 → 字符串值）
     */
    private final Map<String, Map<String, String>> overlays = new ConcurrentHashMap<>();

    private MutablePropertySources pristineSources;
    private Binder pristineBinder;
    private Binder environmentBinder;

    public SysConfigService(ConfigurableEnvironment environment, SysConfigMapper mapper,
                            List<SettingsDomain> domains) {
        this.environment = environment;
        this.mapper = mapper;
        this.domains = domains;
    }

    @PostConstruct
    void init() {
        pristineSources = new MutablePropertySources();
        for (PropertySource<?> ps : environment.getPropertySources()) {
            if (!SysConfigEnvironmentPostProcessor.SOURCE_NAME.equals(ps.getName())) {
                pristineSources.addLast(ps);
            }
        }
        pristineBinder = binder(pristineSources);
        environmentBinder = Binder.get(environment);
        try {
            for (SysConfigEntity row : mapper.selectList(null)) {
                overlays.put(row.getConfigKey(), json.readValue(row.getConfigValue(),
                        new TypeReference<Map<String, String>>() {
                        }));
            }
            log.info("配置中心已加载: {} 个域有 DB 覆盖", overlays.size());
        } catch (Exception e) {
            log.warn("sys_config 读取失败（表不存在？），配置覆盖未加载，保存前请先建表: {}", e.getMessage());
        }
    }

    public SettingsSchemaVO schema() {
        List<SettingsSchemaVO.Domain> result = new ArrayList<>();
        for (SettingsDomain domain : domains) {
            Map<String, Object> pristineFlat = flatten(bind(pristineBinder, domain));
            Map<String, Object> effectiveFlat = flatten(bind(environmentBinder, domain));
            Map<String, Object> savedFlat = overlays.containsKey(domain.key())
                    ? flatten(bind(overlayBinder(domain), domain)) : pristineFlat;
            boolean pendingRestart = domain.fields().stream()
                    .filter(FieldMeta::restart)
                    .anyMatch(f -> !norm(savedFlat.get(f.name())).equals(norm(effectiveFlat.get(f.name()))));
            List<SettingsSchemaVO.Field> fields = domain.fields().stream()
                    .map(f -> new SettingsSchemaVO.Field(f.name(), f.label(), f.type().name(), f.description(),
                            f.options(), f.min(), f.max(), f.restart(), f.secret(),
                            display(pristineFlat.get(f.name()), f), display(savedFlat.get(f.name()), f)))
                    .toList();
            result.add(new SettingsSchemaVO.Domain(domain.key(), domain.title(), domain.description(),
                    pendingRestart, fields));
        }
        return new SettingsSchemaVO(result);
    }

    public SettingsSaveVO save(String key, Map<String, Object> values) {
        SettingsDomain domain = domain(key);
        Set<String> known = domain.fields().stream().map(FieldMeta::name).collect(Collectors.toSet());
        for (String name : values.keySet()) {
            if (!known.contains(name)) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "未知配置项: " + name);
            }
        }
        Map<String, String> existing = overlays.getOrDefault(key, Map.of());
        Map<String, String> next = new LinkedHashMap<>();
        for (FieldMeta f : domain.fields()) {
            String fullKey = domain.prefix() + "." + f.name();
            Object raw = values.get(f.name());
            if (f.secret()) {
                String text = raw == null ? "" : String.valueOf(raw).strip();
                if (text.isEmpty()) {
                    // 留空 = 保持原值（DB 有覆盖沿用覆盖，否则继续走 yml/env）
                    if (existing.containsKey(fullKey)) {
                        next.put(fullKey, existing.get(fullKey));
                    }
                } else {
                    next.put(fullKey, text);
                }
                continue;
            }
            if (raw == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "缺少配置项: " + f.label());
            }
            next.put(fullKey, stringify(f, raw));
        }
        Map<String, Object> effectiveFlat = flatten(bind(environmentBinder, domain));
        upsert(key, next);
        overlays.put(key, next);
        Object merged = bind(overlayBinder(domain), domain);
        domain.refresh(merged);
        log.info("配置已保存: domain={}, 覆盖项={}", key, next.size());
        return result(domain, flatten(merged), effectiveFlat);
    }

    public SettingsSaveVO reset(String key) {
        SettingsDomain domain = domain(key);
        mapper.delete(new LambdaQueryWrapper<SysConfigEntity>().eq(SysConfigEntity::getConfigKey, key));
        overlays.remove(key);
        Object pristine = bind(pristineBinder, domain);
        domain.refresh(pristine);
        log.info("配置已重置为 yml 默认: domain={}", key);
        return result(domain, flatten(pristine), flatten(bind(environmentBinder, domain)));
    }

    /**
     * 变更结果：需重启字段 = restart 且保存值与当前运行值不同；热生效项 = 非 restart 且值有变化
     */
    private SettingsSaveVO result(SettingsDomain domain, Map<String, Object> savedFlat,
                                  Map<String, Object> effectiveFlat) {
        List<String> restartFields = new ArrayList<>();
        int hotFields = 0;
        for (FieldMeta f : domain.fields()) {
            boolean changed = !norm(savedFlat.get(f.name())).equals(norm(effectiveFlat.get(f.name())));
            if (!changed) {
                continue;
            }
            if (f.restart()) {
                restartFields.add(f.label());
            } else {
                hotFields++;
            }
        }
        return new SettingsSaveVO(restartFields, hotFields);
    }

    private SettingsDomain domain(String key) {
        return domains.stream().filter(d -> d.key().equals(key)).findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "未知配置域: " + key));
    }

    private Object bind(Binder binder, SettingsDomain domain) {
        return binder.bindOrCreate(domain.prefix(), Bindable.of(domain.shape()));
    }

    /**
     * DB 覆盖铺在 pristine 之上（与启动期 EPP 同构），占位符仍按全源解析
     */
    private Binder overlayBinder(SettingsDomain domain) {
        MutablePropertySources sources = new MutablePropertySources();
        Map<String, Object> full = new LinkedHashMap<>(overlays.getOrDefault(domain.key(), Map.of()));
        sources.addFirst(new MapPropertySource("annoSysConfigOverlay:" + domain.key(), full));
        for (PropertySource<?> ps : pristineSources) {
            sources.addLast(ps);
        }
        return binder(sources);
    }

    private static Binder binder(MutablePropertySources sources) {
        return new Binder(ConfigurationPropertySources.from(sources),
                new PropertySourcesPlaceholdersResolver(sources));
    }

    /**
     * record → 扁平 kebab 键值（嵌套 record 点号展开，列表保持数组）
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> flatten(Object shape) {
        Map<String, Object> nested = kebab.convertValue(shape, new TypeReference<Map<String, Object>>() {
        });
        Map<String, Object> flat = new LinkedHashMap<>();
        flattenInto("", nested, flat);
        return flat;
    }

    @SuppressWarnings("unchecked")
    private static void flattenInto(String prefix, Map<String, Object> source, Map<String, Object> target) {
        source.forEach((key, value) -> {
            String full = prefix.isEmpty() ? key : prefix + "." + key;
            if (value instanceof Map<?, ?> map) {
                flattenInto(full, (Map<String, Object>) map, target);
            } else if (value instanceof List<?> list) {
                // @DefaultValue("") 的 List<Long> 会被绑成 [null]（空串元素转 null），展示/比对一律滤掉
                target.put(full, list.stream().filter(Objects::nonNull).toList());
            } else {
                target.put(full, value);
            }
        });
    }

    /**
     * 变更比对归一化：列表逗号拼接（与 DB 存储同形，滤 null 元素），null 视空串
     */
    private static String norm(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof List<?> list) {
            return list.stream().filter(Objects::nonNull).map(String::valueOf).collect(Collectors.joining(","));
        }
        return String.valueOf(value);
    }

    private static Object display(Object value, FieldMeta f) {
        return f.secret() ? mask(norm(value)) : value;
    }

    /**
     * 密钥掩码：只露首尾各 3 位（短值全遮），读接口永不回明文
     */
    private static String mask(String value) {
        if (value.isEmpty()) {
            return "";
        }
        return value.length() <= 8 ? "****" : value.substring(0, 3) + "****" + value.substring(value.length() - 3);
    }

    /**
     * 按字段类型校验并归一为字符串（DB/PropertySource 统一字符串形态，列表逗号分隔）
     */
    private static String stringify(FieldMeta f, Object raw) {
        return switch (f.type()) {
            case BOOL -> {
                if (raw instanceof Boolean b) {
                    yield b.toString();
                }
                String text = String.valueOf(raw).strip();
                if (!"true".equalsIgnoreCase(text) && !"false".equalsIgnoreCase(text)) {
                    throw invalid(f, "应为 true/false");
                }
                yield text.toLowerCase();
            }
            case INT, LONG -> {
                long value = parseLong(f, raw);
                checkRange(f, value);
                yield Long.toString(value);
            }
            case DECIMAL -> {
                double value = parseDouble(f, raw);
                checkRange(f, value);
                yield Double.toString(value);
            }
            case TEXT -> String.valueOf(raw);
            case SECRET -> String.valueOf(raw);
            case ENUM -> {
                String text = String.valueOf(raw);
                if (!f.options().contains(text)) {
                    throw invalid(f, "可选值: " + String.join("/", f.options()));
                }
                yield text;
            }
            case LIST_TEXT -> {
                List<?> items = asList(f, raw);
                List<String> texts = items.stream().filter(Objects::nonNull)
                        .map(String::valueOf).filter(t -> !t.isBlank()).toList();
                if (texts.stream().anyMatch(t -> t.contains(","))) {
                    throw invalid(f, "列表条目不能含逗号");
                }
                yield String.join(",", texts);
            }
            case LIST_LONG -> {
                List<?> items = asList(f, raw);
                yield items.stream().filter(Objects::nonNull)
                        .filter(item -> !String.valueOf(item).isBlank())
                        .map(item -> Long.toString(parseLong(f, item)))
                        .collect(Collectors.joining(","));
            }
        };
    }

    private static List<?> asList(FieldMeta f, Object raw) {
        if (raw instanceof List<?> list) {
            return list;
        }
        throw invalid(f, "应为数组");
    }

    private static long parseLong(FieldMeta f, Object raw) {
        try {
            return raw instanceof Number number ? number.longValue()
                    : Long.parseLong(String.valueOf(raw).strip());
        } catch (NumberFormatException e) {
            throw invalid(f, "应为整数");
        }
    }

    private static double parseDouble(FieldMeta f, Object raw) {
        try {
            return raw instanceof Number number ? number.doubleValue()
                    : Double.parseDouble(String.valueOf(raw).strip());
        } catch (NumberFormatException e) {
            throw invalid(f, "应为数字");
        }
    }

    private static void checkRange(FieldMeta f, double value) {
        if ((f.min() != null && value < f.min()) || (f.max() != null && value > f.max())) {
            throw invalid(f, "取值范围 " + f.min() + " ~ " + f.max());
        }
    }

    private static BusinessException invalid(FieldMeta f, String reason) {
        return new BusinessException(ErrorCode.BAD_REQUEST, f.label() + " " + reason);
    }

    private void upsert(String key, Map<String, String> entries) {
        try {
            String value = json.writeValueAsString(entries);
            SysConfigEntity row = mapper.selectOne(new LambdaQueryWrapper<SysConfigEntity>()
                    .eq(SysConfigEntity::getConfigKey, key));
            if (row == null) {
                row = new SysConfigEntity();
                row.setConfigKey(key);
                row.setConfigValue(value);
                mapper.insert(row);
            } else {
                row.setConfigValue(value);
                mapper.updateById(row);
            }
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "配置保存失败（sys_config 表不存在？）: " + e.getMessage());
        }
    }
}