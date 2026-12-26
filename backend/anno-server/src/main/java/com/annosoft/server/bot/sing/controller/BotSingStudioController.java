package com.annosoft.server.bot.sing.controller;

import com.annosoft.common.result.R;
import com.annosoft.server.bot.sing.service.SingStudioService;
import com.annosoft.server.bot.sing.vo.SingStudioVO;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 点唱台接口（独立前端页面，与 bot [SING] 点唱共用同一台式机歌声服务）：
 * 选项/服务状态、网易云搜歌候选、生成翻唱、历史作品列表、音频读取。只生成试听/下载，不下发 QQ 消息。
 */
@RestController
@RequestMapping("/api/bot/sing")
public class BotSingStudioController {

    private final SingStudioService studioService;

    public BotSingStudioController(SingStudioService studioService) {
        this.studioService = studioService;
    }

    @GetMapping("/options")
    public R<SingStudioVO.Options> options() {
        return R.ok(studioService.options());
    }

    @GetMapping("/search")
    public R<SingStudioVO.SearchResult> search(@RequestParam(value = "q", required = false) String query) {
        return R.ok(studioService.search(query));
    }

    @PostMapping("/generate")
    public R<SingStudioVO.CoverItem> generate(@RequestBody SingStudioVO.GenerateRequest request) {
        return R.ok(studioService.generate(request));
    }

    @GetMapping("/history")
    public R<SingStudioVO.History> history() {
        return R.ok(studioService.history());
    }

    @GetMapping("/audio/{fileName}")
    public ResponseEntity<byte[]> audio(@PathVariable String fileName) {
        SingStudioVO.LoadedAudio audio = studioService.loadAudio(fileName);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(audio.mimeType()))
                .cacheControl(CacheControl.noCache())
                .body(audio.bytes());
    }
}
