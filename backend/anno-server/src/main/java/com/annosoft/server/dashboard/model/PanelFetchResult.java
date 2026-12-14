package com.annosoft.server.dashboard.model;

/**
 * 单个面板的抓取结果（sealed 领域模型）。
 * <p>
 * 用「Success / Failure 两种互斥状态」替代「数据 + 异常字段混在一个类」的传统写法：
 * 不可能出现「成功但带失败原因」或「失败却带面板数据」的非法状态，
 * 合法状态全部由类型表达，消费方 switch 时编译器强制覆盖两种情况。
 */
public sealed interface PanelFetchResult {

    /**
     * 抓取成功
     *
     * @param workerThread 执行本次抓取的线程名（虚拟线程演示用：观察线程复用情况）
     */
    record Success(Panel panel, long costMillis, String workerThread) implements PanelFetchResult {
    }

    /**
     * 抓取失败
     */
    record Failure(String panelName, String reason) implements PanelFetchResult {
    }
}
