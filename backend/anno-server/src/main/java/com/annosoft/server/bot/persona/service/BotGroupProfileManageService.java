package com.annosoft.server.bot.persona.service;

import com.annosoft.common.exception.BusinessException;
import com.annosoft.common.result.ErrorCode;
import com.annosoft.server.bot.persona.persistence.BotGroupMemberEntity;
import com.annosoft.server.bot.persona.persistence.BotGroupMemberMapper;
import com.annosoft.server.bot.persona.persistence.BotGroupProfileEntity;
import com.annosoft.server.bot.persona.persistence.BotGroupProfileMapper;
import com.annosoft.server.bot.persona.vo.GroupMemberVO;
import com.annosoft.server.bot.persona.vo.GroupProfileSaveRequest;
import com.annosoft.server.bot.persona.vo.GroupProfileVO;
import com.annosoft.server.bot.persona.vo.MemberSaveRequest;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 群档案与成员档案管理（前端群档案页）：档案按群号 upsert、成员只改人工字段 persona/notes，
 * 均实时查库改完即时生效；display_name/role/last_seen 由群消息事件自动刷新，此处不触碰。
 */
@Service
public class BotGroupProfileManageService {

    private final BotGroupProfileMapper profileMapper;
    private final BotGroupMemberMapper memberMapper;

    public BotGroupProfileManageService(BotGroupProfileMapper profileMapper, BotGroupMemberMapper memberMapper) {
        this.profileMapper = profileMapper;
        this.memberMapper = memberMapper;
    }

    public List<GroupProfileVO> list() {
        return profileMapper.selectList(new LambdaQueryWrapper<BotGroupProfileEntity>()
                        .orderByAsc(BotGroupProfileEntity::getGroupId)).stream()
                .map(BotGroupProfileManageService::toVO)
                .toList();
    }

    public GroupProfileVO upsert(long groupId, GroupProfileSaveRequest request) {
        BotGroupProfileEntity entity = profileMapper.selectOne(new LambdaQueryWrapper<BotGroupProfileEntity>()
                .eq(BotGroupProfileEntity::getGroupId, groupId));
        if (entity == null) {
            entity = new BotGroupProfileEntity();
            entity.setGroupId(groupId);
            apply(entity, request);
            profileMapper.insert(entity);
        } else {
            apply(entity, request);
            profileMapper.updateById(entity);
        }
        return toVO(entity);
    }

    public List<GroupMemberVO> members(long groupId) {
        return memberMapper.selectList(new LambdaQueryWrapper<BotGroupMemberEntity>()
                        .eq(BotGroupMemberEntity::getGroupId, groupId)
                        .orderByAsc(BotGroupMemberEntity::getMemberQq)).stream()
                .map(BotGroupProfileManageService::toVO)
                .toList();
    }

    public void updateMember(long groupId, long memberQq, MemberSaveRequest request) {
        int rows = memberMapper.update(null, new LambdaUpdateWrapper<BotGroupMemberEntity>()
                .eq(BotGroupMemberEntity::getGroupId, groupId)
                .eq(BotGroupMemberEntity::getMemberQq, memberQq)
                .set(BotGroupMemberEntity::getPersona, request.persona())
                .set(BotGroupMemberEntity::getNotes, request.notes()));
        if (rows == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "成员档案不存在（成员发言后自动建档）: " + memberQq);
        }
    }

    private static void apply(BotGroupProfileEntity entity, GroupProfileSaveRequest request) {
        entity.setGroupName(request.groupName());
        entity.setPresetKey(request.presetKey());
        entity.setRelations(request.relations());
        entity.setTopics(request.topics());
        entity.setNotes(request.notes());
    }

    private static GroupProfileVO toVO(BotGroupProfileEntity entity) {
        return new GroupProfileVO(entity.getGroupId(), entity.getGroupName(), entity.getPresetKey(),
                entity.getRelations(), entity.getTopics(), entity.getNotes(), entity.getUpdateTime());
    }

    private static GroupMemberVO toVO(BotGroupMemberEntity entity) {
        return new GroupMemberVO(entity.getId(), entity.getMemberQq(), entity.getDisplayName(), entity.getRole(),
                entity.getPersona(), entity.getNotes(), entity.getLastSeen());
    }
}