package com.educycle.ai.service;

import com.educycle.infrastructure.config.EduCycleProperties;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 有界执行器（10 §3）：全局并发 max-concurrent + 队列 queue；
 * 队列满时提交抛 {@link RejectedExecutionException}，由任务服务把任务置 FAILED（AI_BUSY）允许重试。
 */
@Component
public class AiTaskExecutor {

    private final ThreadPoolExecutor pool;

    public AiTaskExecutor(EduCycleProperties props) {
        int concurrent = Math.max(1, props.getAi().getMaxConcurrent());
        int queue = Math.max(1, props.getAi().getQueue());
        this.pool = new ThreadPoolExecutor(concurrent, concurrent, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(queue),
                r -> {
                    Thread t = new Thread(r, "ai-task-worker");
                    t.setDaemon(true);
                    return t;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }

    public void execute(Runnable task) {
        pool.execute(task);
    }

    @PreDestroy
    void shutdown() {
        pool.shutdownNow();
    }
}
