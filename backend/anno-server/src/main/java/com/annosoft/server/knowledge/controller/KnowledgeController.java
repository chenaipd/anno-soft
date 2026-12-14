package com.annosoft.server.knowledge.controller;

import com.annosoft.common.result.R;
import com.annosoft.server.knowledge.service.KnowledgeManageService;
import com.annosoft.server.knowledge.vo.KnowledgeDocVO;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 知识库管理接口（前端知识库页）：上传入库 / 列表 / 删除。
 * anno.rag.enabled=false 时本 Controller 不装配，接口 404
 */
@RestController
@RequestMapping("/api/knowledge/docs")
@ConditionalOnProperty(prefix = "anno.rag", name = "enabled", havingValue = "true")
public class KnowledgeController {

    private final KnowledgeManageService knowledgeManageService;

    public KnowledgeController(KnowledgeManageService knowledgeManageService) {
        this.knowledgeManageService = knowledgeManageService;
    }

    @PostMapping
    public R<KnowledgeDocVO> upload(@RequestParam("file") MultipartFile file) {
        return R.ok(KnowledgeDocVO.from(knowledgeManageService.upload(file)));
    }

    @GetMapping
    public R<List<KnowledgeDocVO>> list() {
        return R.ok(knowledgeManageService.list().stream().map(KnowledgeDocVO::from).toList());
    }

    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable long id) {
        knowledgeManageService.delete(id);
        return R.ok();
    }
}