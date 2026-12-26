package com.annosoft.server.bot.sing.service;

import com.annosoft.onebot.client.OneBotClient;
import com.annosoft.redis.config.AnnoRedisProperties;
import com.annosoft.server.bot.chat.BotChatContextStore;
import com.annosoft.server.bot.groupchat.service.BotGroupChatStore;
import com.annosoft.server.bot.music.client.NetEaseMusicClient;
import com.annosoft.server.bot.music.service.BotMusicShareService;
import com.annosoft.server.bot.record.service.BotMessageRecorder;
import com.annosoft.server.bot.sing.client.SingServiceClient;
import com.annosoft.server.bot.sing.config.BotSingProperties;
import com.annosoft.server.bot.sing.config.BotSingSettings;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;

class BotSingServiceTest {

    @Test
    void stripsMarkerAndReturnsQueryWhenReady() {
        BotSingService.ReplyWithSing result = service(true)
                .split("好，我唱给你听\n[SING:夜に駆ける YOASOBI]");
        assertEquals("好，我唱给你听", result.text());
        assertEquals("夜に駆ける YOASOBI", result.query());
        assertNull(result.durationSec());
    }

    @Test
    void parsesOptionalDurationSuffix() {
        BotSingService.ReplyWithSing result = service(true)
                .split("来一段 [SING:晴天 周杰伦|15s]");
        assertEquals("来一段", result.text());
        assertEquals("晴天 周杰伦", result.query());
        assertEquals(15, result.durationSec());
    }

    @Test
    void acceptsFullWidthPipeAndSecondsWordAndClampsRange() {
        BotSingService.ReplyWithSing fullWidth = service(true).split("[SING:小幸运 田馥甄｜20秒]");
        assertEquals("小幸运 田馥甄", fullWidth.query());
        assertEquals(20, fullWidth.durationSec());

        BotSingService.ReplyWithSing tooLong = service(true).split("[SING:晴天 周杰伦|999]");
        assertEquals("晴天 周杰伦", tooLong.query());
        assertEquals(60, tooLong.durationSec());

        BotSingService.ReplyWithSing tooShort = service(true).split("[SING:晴天 周杰伦|2]");
        assertEquals("晴天 周杰伦", tooShort.query());
        assertEquals(5, tooShort.durationSec());
    }

    @Test
    void keepsNonNumericPipeAsSongQuery() {
        BotSingService.ReplyWithSing result = service(true).split("[SING:歌名|歌手]");
        assertEquals("歌名|歌手", result.query());
        assertNull(result.durationSec());
    }

    @Test
    void stripsMarkerWithoutTriggerWhenNotReady() {
        BotSingService.ReplyWithSing result = service(false)
                .split("好，我唱给你听 [SING:晴天 周杰伦]");
        assertEquals("好，我唱给你听", result.text());
        assertNull(result.query());
    }

    @Test
    void keepsReplyWithoutMarker() {
        BotSingService.ReplyWithSing result = service(true).split("今天天气不错");
        assertEquals("今天天气不错", result.text());
        assertNull(result.query());
    }

    @Test
    void acceptsCaseInsensitiveAndFullWidthColon() {
        BotSingService.ReplyWithSing result = service(true).split("[sing：小幸运 田馥甄] 来一段");
        assertEquals("来一段", result.text());
        assertEquals("小幸运 田馥甄", result.query());
    }

    @Test
    void emptySongNameDoesNotTrigger() {
        BotSingService.ReplyWithSing result = service(true).split("给你唱一首 [SING: ]");
        assertEquals("给你唱一首", result.text());
        assertNull(result.query());
    }

    private BotSingService service(boolean configured) {
        BotSingSettings settings = new BotSingSettings(new BotSingProperties(
                true,
                configured ? "http://192.168.1.10:9881" : "",
                "test-token",
                "ying",
                3,
                55,
                30,
                300_000,
                "data/bot-songs"));
        SingServiceClient client = new SingServiceClient(settings);
        NetEaseMusicClient musicClient = mock(NetEaseMusicClient.class);
        SingCoverService coverService = new SingCoverService(musicClient, client, settings);
        @SuppressWarnings("unchecked")
        ObjectProvider<BotMusicShareService> musicProvider = mock(ObjectProvider.class);
        return new BotSingService(
                musicClient,
                coverService,
                settings,
                mock(OneBotClient.class),
                mock(BotMessageRecorder.class),
                mock(BotGroupChatStore.class),
                mock(BotChatContextStore.class),
                musicProvider,
                mock(StringRedisTemplate.class),
                mock(AnnoRedisProperties.class));
    }
}
