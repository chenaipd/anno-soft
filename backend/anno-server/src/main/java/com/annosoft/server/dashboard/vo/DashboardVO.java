package com.annosoft.server.dashboard.vo;

import java.util.List;

/**
 * 看板聚合结果（record：不可变值对象）。
 * <p>
 * 注意：这里刻意不让领域层的 sealed 类型（Panel/PanelFetchResult）直接进 Jackson——
 * sealed 多态序列化需要 @JsonTypeInfo 注解，会把序列化细节污染进领域模型。
 * 正确姿势：用 switch 模式匹配把 sealed 层级映射成扁平的接口层 DTO。
 */
public record DashboardVO(String mode, long elapsedMillis, String serverThread,
                          List<PanelOutcome> panels, List<String> workerThreads) {

    /**
     * 单个面板的抓取结果（扁平 DTO，隔离领域模型与 JSON 结构）
     */
    public record PanelOutcome(String panel, boolean ok, String detail, long costMillis, String threadName) {
    }
}
