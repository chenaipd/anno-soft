package com.annosoft.server.bot.persona.service;

import com.annosoft.server.bot.persona.persistence.BotGroupMemberEntity;
import com.annosoft.server.bot.persona.persistence.BotGroupMemberMapper;
import com.annosoft.server.bot.persona.persistence.BotGroupProfileEntity;
import com.annosoft.server.bot.persona.persistence.BotGroupProfileMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 群知识加载器：群档案（bot_group_profile，人工维护的关系/话题/备注）+ 群成员
 * （bot_group_member，事件自动建档）。重启时预热一次打印档案数（核对知识库情况）；
 * 每次群聊 AI 调用实时查库（同 {@link BotAiPresetLoader}），改库立即生效无需重启。
 * 查库异常返回 null / 空表，调用方按「无档案」处理（只用默认人格，不影响回复链路）。
 */
@Slf4j
@Component
public class BotGroupProfileLoader {

    private final BotGroupProfileMapper mapper;
    private final BotGroupMemberMapper memberMapper;

    public BotGroupProfileLoader(BotGroupProfileMapper mapper, BotGroupMemberMapper memberMapper) {
        this.mapper = mapper;
        this.memberMapper = memberMapper;
    }

    @PostConstruct
    void warmUp() {
        try {
            List<BotGroupProfileEntity> all = mapper.selectList(null);
            log.info("群档案预热完成: 共 {} 个群建档（bot_group_profile）", all.size());
        } catch (Exception e) {
            log.warn("群档案表不可用（尚未建表或 MySQL 异常），群聊将以无档案模式运行: {}", e.getMessage());
        }
    }

    /**
     * @return 群档案；未建档 / 查库异常返回 null
     */
    public BotGroupProfileEntity loadProfile(long groupId) {
        try {
            return mapper.selectOne(new LambdaQueryWrapper<BotGroupProfileEntity>()
                    .eq(BotGroupProfileEntity::getGroupId, groupId));
        } catch (Exception e) {
            log.error("群档案加载失败: groupId={}", groupId, e);
            return null;
        }
    }

    /**
     * @return 群成员列表（bot 自己也在表里，渲染时按 selfId 过滤）；表不可用返回空表
     */
    public List<BotGroupMemberEntity> loadMembers(long groupId) {
        try {
            return memberMapper.selectList(new LambdaQueryWrapper<BotGroupMemberEntity>()
                    .eq(BotGroupMemberEntity::getGroupId, groupId)
                    .orderByAsc(BotGroupMemberEntity::getMemberQq));
        } catch (Exception e) {
            log.error("群成员加载失败: groupId={}", groupId, e);
            return List.of();
        }
    }
}
