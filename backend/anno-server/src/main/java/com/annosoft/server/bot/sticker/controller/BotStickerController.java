package com.annosoft.server.bot.sticker.controller;

import com.annosoft.common.result.R;
import com.annosoft.server.bot.sticker.service.BotStickerManageService;
import com.annosoft.server.bot.sticker.vo.BotStickerPageVO;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;

/**
 * 表情库管理接口（前端表情包页）：分页列表 + 单删/批删 + 本地持久图片代理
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

    /**
     * 本地持久图片：读 data/bot-stickers 缓存字节返回；缺失时同步补拉并落盘；不可用返回 404
     */
    @GetMapping("/{id}/image")
    public ResponseEntity<byte[]> image(@PathVariable long id) {
        BotStickerManageService.LoadedImage image = botStickerManageService.loadImage(id);
        if (image == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(image.mimeType()))
                .cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePrivate())
                .body(image.bytes());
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
