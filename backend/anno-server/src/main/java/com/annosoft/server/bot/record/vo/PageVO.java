package com.annosoft.server.bot.record.vo;

import java.util.List;

/**
 * 通用分页响应 VO
 */
public record PageVO<T>(
        long total,
        long page,
        long size,
        List<T> records) {
}
