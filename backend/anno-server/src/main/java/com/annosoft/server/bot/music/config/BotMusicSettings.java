package com.annosoft.server.bot.music.config;

import com.annosoft.server.settings.model.FieldMeta;
import com.annosoft.server.settings.service.SettingsDomain;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.annosoft.server.settings.model.FieldMeta.Type.BOOL;
import static com.annosoft.server.settings.model.FieldMeta.Type.INT;
import static com.annosoft.server.settings.model.FieldMeta.Type.SECRET;

/**
 * 音乐卡片分享配置持有器：每日限额每次分享实时读，热生效；enabled 挂 Bean 装配，需重启。
 */
@Component
@Order(50)
public class BotMusicSettings implements SettingsDomain {

    private volatile BotMusicProperties current;

    public BotMusicSettings(BotMusicProperties props) {
        this.current = props;
    }

    public BotMusicProperties current() {
        return current;
    }

    @Override
    public void refresh(Object merged) {
        this.current = (BotMusicProperties) merged;
    }

    @Override
    public String key() {
        return "bot.music";
    }

    @Override
    public String title() {
        return "音乐分享";
    }

    @Override
    public String description() {
        return "[MUSIC:歌名 歌手] 标记搜歌补发音乐卡片（网易云）；开关需重启，限额与 Cookie 保存即生效";
    }

    @Override
    public String prefix() {
        return "anno.music";
    }

    @Override
    public Class<?> shape() {
        return BotMusicProperties.class;
    }

    @Override
    public List<FieldMeta> fields() {
        return List.of(
                FieldMeta.of("enabled", "音乐分享总开关", BOOL, "关闭后提示词不出现 [MUSIC]；Bean 装配需重启").needsRestart(),
                FieldMeta.of("daily-limit-per-group", "每群每日上限（张）", INT, "音卡走第三方签名服务，超限当天静默不分享；私聊不受此限").range(0, 100),
                FieldMeta.of("cookie", "网易云 Cookie", SECRET,
                        "登录 music.163.com 后复制的 Cookie（含 MUSIC_U=...，也可只填 MUSIC_U 的值）；"
                                + "点唱取原曲时用于解锁 VIP 歌曲播放地址，留空保持原值/仅能取匿名可播歌曲"));
    }
}