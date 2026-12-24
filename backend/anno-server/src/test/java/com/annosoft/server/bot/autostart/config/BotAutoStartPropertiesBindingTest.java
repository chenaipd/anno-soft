package com.annosoft.server.bot.autostart.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 自动拉起通用进程描述的绑定回归：yml 列表里的 ${ENV:} 占位符必须解析成真实值
 * （token 不进仓库，只从环境变量注入）；未配置时 args/env 的 @DefaultValue("") 必须安全落空
 */
class BotAutoStartPropertiesBindingTest {

    @Test
    void bindsListArgsAndEnvWithPlaceholders() {
        Map<String, Object> props = new LinkedHashMap<>();
        String p = "anno.autostart.bot.";
        props.put(p + "command", "/Users/x/apps/LuckyLillia/start.sh");
        props.put(p + "args[0]", "--onebot-http-port=3000");
        props.put(p + "args[1]", "--onebot-http-token=${ONEBOT_API_TOKEN:}");
        props.put(p + "env[0]", "AUTH_TOKEN=${LLBOT_AUTH_TOKEN:}");
        props.put(p + "pgrep-pattern", "LuckyLillia");
        props.put(p + "log-name", "llbot");
        props.put("ONEBOT_API_TOKEN", "api-secret");
        props.put("LLBOT_AUTH_TOKEN", "auth-secret");

        BotAutoStartProperties bound = bind(props);

        assertEquals("/Users/x/apps/LuckyLillia/start.sh", bound.bot().command());
        assertEquals(List.of("--onebot-http-port=3000", "--onebot-http-token=api-secret"), bound.bot().args());
        assertEquals(List.of("AUTH_TOKEN=auth-secret"), bound.bot().env());
        assertEquals("LuckyLillia", bound.bot().pgrepPattern());
        assertEquals("llbot", bound.bot().logName());
        assertEquals(60, bound.bot().readyTimeoutSeconds());
        assertTrue(bound.bot().enabled());
    }

    @Test
    void emptyConfigBindsSafely() {
        BotAutoStartProperties bound = bind(new LinkedHashMap<>());

        assertFalse(bound.enabled());
        assertTrue(bound.bot().enabled());
        assertEquals("", bound.bot().command());
        assertTrue(bound.bot().args().stream().allMatch(a -> a == null || a.isBlank()));
        assertTrue(bound.bot().env().stream().allMatch(e -> e == null || e.isBlank()));
        assertEquals("", bound.bot().pgrepPattern());
    }

    private static BotAutoStartProperties bind(Map<String, Object> props) {
        MutablePropertySources sources = new MutablePropertySources();
        sources.addFirst(new MapPropertySource("test", props));
        Binder binder = new Binder(ConfigurationPropertySources.from(sources),
                new PropertySourcesPlaceholdersResolver(sources));
        return binder.bindOrCreate("anno.autostart", Bindable.of(BotAutoStartProperties.class));
    }
}
