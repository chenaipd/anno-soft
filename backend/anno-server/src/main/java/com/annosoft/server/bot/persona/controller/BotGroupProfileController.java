package com.annosoft.server.bot.persona.controller;

import com.annosoft.common.result.R;
import com.annosoft.server.bot.persona.service.BotGroupProfileManageService;
import com.annosoft.server.bot.persona.vo.GroupMemberVO;
import com.annosoft.server.bot.persona.vo.GroupProfileSaveRequest;
import com.annosoft.server.bot.persona.vo.GroupProfileVO;
import com.annosoft.server.bot.persona.vo.MemberSaveRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 群档案管理接口（前端群档案页）：档案列表/按群 upsert + 成员名册/人工字段编辑
 */
@RestController
@RequestMapping("/api/bot/group-profiles")
public class BotGroupProfileController {

    private final BotGroupProfileManageService profileManageService;

    public BotGroupProfileController(BotGroupProfileManageService profileManageService) {
        this.profileManageService = profileManageService;
    }

    @GetMapping
    public R<List<GroupProfileVO>> list() {
        return R.ok(profileManageService.list());
    }

    @PutMapping("/{groupId}")
    public R<GroupProfileVO> upsert(@PathVariable long groupId, @RequestBody GroupProfileSaveRequest request) {
        return R.ok(profileManageService.upsert(groupId, request));
    }

    @GetMapping("/{groupId}/members")
    public R<List<GroupMemberVO>> members(@PathVariable long groupId) {
        return R.ok(profileManageService.members(groupId));
    }

    @PutMapping("/{groupId}/members/{memberQq}")
    public R<Void> updateMember(@PathVariable long groupId, @PathVariable long memberQq,
                                @RequestBody MemberSaveRequest request) {
        profileManageService.updateMember(groupId, memberQq, request);
        return R.ok();
    }
}