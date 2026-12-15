package com.annosoft.server.bot.groupchat.config;

import com.annosoft.server.settings.model.FieldMeta;
import com.annosoft.server.settings.service.SettingsDomain;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.annosoft.server.settings.model.FieldMeta.Type.BOOL;
import static com.annosoft.server.settings.model.FieldMeta.Type.DECIMAL;
import static com.annosoft.server.settings.model.FieldMeta.Type.INT;
import static com.annosoft.server.settings.model.FieldMeta.Type.LIST_LONG;
import static com.annosoft.server.settings.model.FieldMeta.Type.LIST_TEXT;
import static com.annosoft.server.settings.model.FieldMeta.Type.TEXT;

/**
 * 群聊漏斗配置持有器（热生效域）：消费方注入本类而非原始 record，每次调用读 current()，
 * 配置中心保存后原子替换、下一条消息即用新值。唯一例外 proactive-check-seconds
 * 由 @Scheduled fixedDelayString 启动期绑定，标重启。
 */
@Component
@Order(10)
public class GroupChatSettings implements SettingsDomain {

    private volatile GroupChatProperties current;

    public GroupChatSettings(GroupChatProperties props) {
        this.current = props;
    }

    public GroupChatProperties current() {
        return current;
    }

    @Override
    public void refresh(Object merged) {
        this.current = (GroupChatProperties) merged;
    }

    @Override
    public String key() {
        return "bot.group";
    }

    @Override
    public String title() {
        return "群聊漏斗";
    }

    @Override
    public String description() {
        return "触发过滤 → 自保闸门 → AI 哨兵决策的全部参数，保存即生效（主动检查周期除外）";
    }

    @Override
    public String prefix() {
        return "anno.onebot.group";
    }

    @Override
    public Class<?> shape() {
        return GroupChatProperties.class;
    }

    @Override
    public List<FieldMeta> fields() {
        return List.of(
                FieldMeta.of("enabled", "群聊回复总开关", BOOL, "关闭后群消息只落库不回复"),
                FieldMeta.of("preset-key", "默认人格预设", TEXT, "bot_ai_preset.preset_key，群档案可按群覆盖"),
                FieldMeta.of("wake-words", "唤醒词", LIST_TEXT, "消息纯文本包含即触发（忽略大小写）"),
                FieldMeta.of("context-max-messages", "上下文最多条数", INT, "群聊流水渲染的条数上限").range(1, 200),
                FieldMeta.of("context-window-minutes", "上下文时间窗口（分钟）", INT, "与条数双约束，时间衰减是活人感关键").range(1, 1440),
                FieldMeta.of("replies-per-minute", "每群分钟限流", INT, "次/分钟，发言成功才记账").range(1, 120),
                FieldMeta.of("cooldown-seconds", "发言后冷却（秒）", INT, "连续发言强制静默防刷屏").range(0, 3600),
                FieldMeta.of("daily-quota", "每群日配额", INT, "token 成本硬顶，跨天归零").range(0, 10000),
                FieldMeta.of("max-output-tokens", "输出 token 上限", INT, "截断保险不是目标长度，太小会腰斩长回复").range(50, 4000),
                FieldMeta.of("chatter", "闲聊参与", BOOL, "普通消息也进 AI 决策自决插话；每条有文本消息都调 AI，大群建议关"),
                FieldMeta.of("dry-run-groups", "调试群", LIST_LONG, "群内决策照走但回复只打日志不发送，闸门不计数"),
                FieldMeta.of("voice-all-groups", "语音全开群", LIST_LONG, "列表内群每条回复强制转语音（需语音模块开启）"),
                FieldMeta.of("proactive-enabled", "主动说话", BOOL, "定时唤醒检查各群，条件满足时 AI 自决插话"),
                FieldMeta.of("proactive-check-seconds", "主动检查周期（秒）", INT, "@Scheduled 启动期绑定，改后需重启").range(15, 3600).needsRestart(),
                FieldMeta.of("proactive-min-interval-minutes", "主动最小间隔（分钟）", INT, "同群两次主动说话的最小间隔").range(1, 1440),
                FieldMeta.of("proactive-probability", "主动说话概率", DECIMAL, "条件全过时的掷骰概率，说话时刻离散不机械").range(0, 1),
                FieldMeta.of("proactive-quiet-hours", "主动静默时段", TEXT, "HH:mm-HH:mm，支持跨零点，时段内整轮跳过"),
                FieldMeta.of("sticker-fresh-days", "表情新鲜度窗口（天）", INT, "只从窗口内出现的表情里选取").range(1, 30),
                FieldMeta.of("sticker-store-dir", "表情缓存目录", TEXT, "相对工作目录，发送优先本地字节绕开直链过期"),
                FieldMeta.of("chatter-decision-interval-seconds", "闲聊决策窗口（秒）", INT, "同群窗口内最多掷一次骰，防连发连掷").range(5, 3600),
                FieldMeta.of("chatter-min-human-messages", "闲聊流动性·消息门槛", INT, "距 bot 上次发言的他人消息数，与时间门槛是「或」").range(1, 100),
                FieldMeta.of("chatter-min-interval-seconds", "闲聊流动性·时间门槛（秒）", INT, "慢聊不必攒满条数，时间到即可再开口").range(10, 3600),
                FieldMeta.of("chatter-probability", "闲聊插话概率", DECIMAL, "决策窗口内的掷骰概率，未中本窗口静默").range(0, 1));
    }
}