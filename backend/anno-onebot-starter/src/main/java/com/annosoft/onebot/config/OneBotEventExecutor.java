package com.annosoft.onebot.config;

import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * 事件分发专用的虚拟线程执行器：每个任务一个虚拟线程、不池化。
 * <p>
 * 自定义销毁语义：先拒绝新任务，限时等待在途事件处理完，超时才强制中断。
 * JDK {@link ExecutorService#close()}（Spring 对 AutoCloseable bean 默认推断的销毁方法）
 * 会<b>无限</b>等待在途任务——一个卡死的 AI HTTP 调用就能把 JVM 关停挂住。
 */
@Slf4j
public class OneBotEventExecutor extends AbstractExecutorService {

    /**
     * 关闭时等待在途事件的上限：AI 单次调用通常数秒，超时说明已卡死
     */
    private static final long SHUTDOWN_TIMEOUT_SECONDS = 5;

    /**
     * 带命名的虚拟线程工厂：线程 dump 里能直接认出 "onebot-N"
     * （{@link Executors#newVirtualThreadPerTaskExecutor()} 生成的线程无名）
     */
    private final ExecutorService delegate =
            Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("onebot-", 1).factory());

    @Override
    public void execute(Runnable command) {
        delegate.execute(command);
    }

    @Override
    public void shutdown() {
        delegate.shutdown();
    }

    @Override
    public List<Runnable> shutdownNow() {
        return delegate.shutdownNow();
    }

    @Override
    public boolean isShutdown() {
        return delegate.isShutdown();
    }

    @Override
    public boolean isTerminated() {
        return delegate.isTerminated();
    }

    @Override
    public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
        return delegate.awaitTermination(timeout, unit);
    }

    /**
     * 销毁方法（Spring 自动推断 AutoCloseable#close）：限时优雅关闭
     */
    @Override
    public void close() {
        delegate.shutdown();
        try {
            if (!delegate.awaitTermination(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                log.warn("anno-onebot 事件处理 {}s 内未结束，强制中断", SHUTDOWN_TIMEOUT_SECONDS);
                delegate.shutdownNow();
            }
        } catch (InterruptedException e) {
            delegate.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
