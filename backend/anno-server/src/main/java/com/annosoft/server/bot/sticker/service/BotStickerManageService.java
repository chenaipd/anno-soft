package com.annosoft.server.bot.sticker.service;

import com.annosoft.server.bot.sticker.persistence.BotStickerEntity;
import com.annosoft.server.bot.sticker.persistence.BotStickerMapper;
import com.annosoft.server.bot.sticker.vo.BotStickerPageVO;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 表情库管理（前端表情包页专用）：last_seen 倒序分页 + 单删/批删 + 本地缓存图片读取。
 * 全量收集后普通照片/截图也入库，删除是主要策展手段（删掉的图不再被 [STICKER] 补发选中）
 */
@Component
public class BotStickerManageService {

    private final BotStickerMapper mapper;
    private final BotStickerImageStore imageStore;

    public BotStickerManageService(BotStickerMapper mapper, BotStickerImageStore imageStore) {
        this.mapper = mapper;
        this.imageStore = imageStore;
    }

    public BotStickerPageVO page(int page, int size) {
        page = Math.clamp(page, 1, 10_000);
        size = Math.clamp(size, 1, 100);
        Page<BotStickerEntity> result = mapper.selectPage(new Page<>(page, size),
                new QueryWrapper<BotStickerEntity>().orderByDesc("last_seen", "id"));
        List<BotStickerPageVO.Item> items = result.getRecords().stream().map(this::toVo).toList();
        return new BotStickerPageVO(result.getTotal(), items);
    }

    /**
     * 读取表情图片字节：优先本地持久缓存；缺失/损坏时同步补拉（记录直链 → OneBot get_image）
     * 并写回磁盘，仍失败返回 null（控制器返回 404，前端显示占位）
     */
    public LoadedImage loadImage(long id) {
        BotStickerEntity entity = mapper.selectById(id);
        if (entity == null) {
            return null;
        }
        byte[] bytes = imageStore.ensureLocal(entity.getFileKey(), entity.getUrl());
        if (bytes == null || bytes.length == 0) {
            return null;
        }
        return new LoadedImage(bytes, BotStickerImageStore.sniffMime(bytes));
    }

    public record LoadedImage(byte[] bytes, String mimeType) {
    }

    public void delete(long id) {
        BotStickerEntity entity = mapper.selectById(id);
        mapper.deleteById(id);
        if (entity != null) {
            imageStore.deleteLocal(entity.getFileKey()); // 行删了字节也要删，不留孤儿文件
        }
    }

    /**
     * 批量删除（前端多选/框选）：行删除 + 本地字节清理，返回实际删除条数。
     * ids 去重过滤后上限 200——单页最多 100 条，余量是防误传大列表打爆 SQL in 子句
     */
    public int deleteBatch(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        List<Long> safe = ids.stream().filter(id -> id != null && id > 0).distinct().limit(200).toList();
        if (safe.isEmpty()) {
            return 0;
        }
        QueryWrapper<BotStickerEntity> inIds = new QueryWrapper<BotStickerEntity>().in("id", safe);
        List<BotStickerEntity> entities = mapper.selectList(inIds);
        int rows = mapper.delete(inIds);
        for (BotStickerEntity entity : entities) {
            imageStore.deleteLocal(entity.getFileKey()); // 行删了字节也要删，不留孤儿文件
        }
        return rows;
    }

    private BotStickerPageVO.Item toVo(BotStickerEntity e) {
        String imageUrl = "/api/bot/stickers/" + e.getId() + "/image";
        return new BotStickerPageVO.Item(e.getId(), e.getFileKey(), e.getSummary(), e.getUrl(),
                e.getSourceChat(), e.getHitCount(), e.getLastSeen() == null ? null : e.getLastSeen().toString(),
                imageStore.hasLocal(e.getFileKey()), imageUrl);
    }
}
