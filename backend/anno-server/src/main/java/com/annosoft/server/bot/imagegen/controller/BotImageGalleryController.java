package com.annosoft.server.bot.imagegen.controller;

import com.annosoft.common.result.R;
import com.annosoft.server.bot.imagegen.service.BotImageGalleryService;
import com.annosoft.server.bot.imagegen.vo.BotImageGalleryVO;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 生图画廊接口：列表、图片字节读取、现场试画（只算不群发）
 */
@RestController
@RequestMapping("/api/bot/images")
public class BotImageGalleryController {

    private final BotImageGalleryService galleryService;

    public BotImageGalleryController(BotImageGalleryService galleryService) {
        this.galleryService = galleryService;
    }

    public record PreviewRequest(String prompt) {
    }

    @GetMapping
    public R<BotImageGalleryVO> overview() {
        return R.ok(galleryService.overview());
    }

    @PostMapping("/preview")
    public R<BotImageGalleryVO.PreviewResult> preview(@RequestBody PreviewRequest request) {
        return R.ok(galleryService.preview(request == null ? null : request.prompt()));
    }

    @GetMapping("/{fileName}")
    public ResponseEntity<byte[]> image(@PathVariable String fileName) {
        BotImageGalleryService.LoadedImage image = galleryService.load(fileName, galleryService.currentStoreDir());
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(image.mimeType()))
                .cacheControl(CacheControl.noCache())
                .body(image.bytes());
    }
}
