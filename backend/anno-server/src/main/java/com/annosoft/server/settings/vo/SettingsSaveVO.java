package com.annosoft.server.settings.vo;

import java.util.List;

/**
 * 保存/重置结果：restartFields 为本次变更且需重启才生效的字段显示名（前端据此提示重启），
 * hotFields 为已热生效的变更项数。
 */
public record SettingsSaveVO(List<String> restartFields, int hotFields) {
}