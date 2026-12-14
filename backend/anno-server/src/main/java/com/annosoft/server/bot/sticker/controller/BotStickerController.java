package com.annosoft.server.bot.sticker.controller;

import com.annosoft.common.result.R;
import com.annosoft.server.bot.sticker.service.BotStickerManageService;
import com.annosoft.server.bot.sticker.vo.BotStickerPageVO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 表情库管理接口（前端表情包页）：分页列表 + 单删/批删
 */
@RestController
@RequestMapping("/api/bot/stickers")
public class BotStickerController {

    private final BotStickerManageService botStickerManageService;

    public BotStickerController(BotStickerManageService botStickerManageService) {
        this.botStickerManageService = botStickerManageService;
    }

    @GetMapping
    public R<BotStickerPageVO> page(@RequestParam(defaultValue = "1") int page,
                                    @RequestParam(defaultValue = "24") int size) {
        return R.ok(botStickerManageService.page(page, size));
    }

    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable long id) {
        botStickerManageService.delete(id);
        return R.ok();
    }

    /** 批量删除：ids=1,2,3 逗号分隔（Spring 自动拆分），返回实际删除条数 */
    @DeleteMapping
    public R<Integer> deleteBatch(@RequestParam List<Long> ids) {
        return R.ok(botStickerManageService.deleteBatch(ids));
    }
}
