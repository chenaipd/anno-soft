package com.annosoft.server.bot.sing.config;

import com.annosoft.server.settings.model.FieldMeta;
import com.annosoft.server.settings.service.SettingsDomain;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.annosoft.server.settings.model.FieldMeta.Type.BOOL;
import static com.annosoft.server.settings.model.FieldMeta.Type.INT;
import static com.annosoft.server.settings.model.FieldMeta.Type.SECRET;
import static com.annosoft.server.settings.model.FieldMeta.Type.TEXT;

/**
 * 点唱配置持有器：base-url / token / 音色 / 限额等每次点唱实时读，热生效；
 * enabled 挂 Bean 装配，需重启。base-url 留空时点唱处于未就绪态（提示词不出现 [SING]）。
 */
@Component
@Order(45)
public class BotSingSettings implements SettingsDomain {

    private volatile BotSingProperties current;

    public BotSingSettings(BotSingProperties props) {
        this.current = props;
    }

    public BotSingProperties current() {
        return current;
    }

    @Override
    public void refresh(Object merged) {
        this.current = (BotSingProperties) merged;
    }

    @Override
    public String key() {
        return "bot.sing";
    }

    @Override
    public String title() {
        return "点唱";
    }

    @Override
    public String description() {
        return "[SING:歌名 歌手] 标记调用局域网台式机歌声服务补发翻唱语音；开关改动需重启，其余保存即生效";
    }

    @Override
    public String prefix() {
        return "anno.sing";
    }

    @Override
    public Class<?> shape() {
        return BotSingProperties.class;
    }

    @Override
    public List<FieldMeta> fields() {
        return List.of(
                FieldMeta.of("enabled", "点唱总开关", BOOL, "关闭后提示词不出现 [SING]；Bean 装配需重启").needsRestart(),
                FieldMeta.of("base-url", "台式机服务地址", TEXT, "http://<局域网IP>:9881；留空=未就绪不启用提示词"),
                FieldMeta.of("token", "服务鉴权 token", SECRET, "对应台式机 config.env 的 SING_API_TOKEN；留空保持原值"),
                FieldMeta.of("voice-id", "音色名", TEXT, "对应台式机 voices/<id>.wav（B2 默认 hotaru_sing）"),
                FieldMeta.of("daily-limit-per-group", "每群每日上限（首）", INT, "台式机单任务约 1~2 分钟，超限当天静默不唱").range(0, 50),
                FieldMeta.of("clip-duration-seconds", "截取高潮段时长（秒）", INT, "默认 30；四级级联定位副歌，建议 30~60 秒（B2 上限 60）").range(5, 60),
                FieldMeta.of("diffusion-steps", "扩散步数", INT, "Seed-VC 步数，B2 推荐 45，越高越细腻越慢").range(10, 50),
                FieldMeta.of("timeout-millis", "调用超时（毫秒）", INT, "需覆盖台式机 240s 推理预算").range(10000, 600000),
                FieldMeta.of("store-dir", "成品缓存目录", TEXT, "相对工作目录：{store-dir}/{voice}/{songId}.mp3"));
    }
}
