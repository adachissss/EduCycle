package com.educycle.ai.service;

import com.educycle.ai.repository.AiTaskRepository;
import com.educycle.infrastructure.error.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/** 启动恢复（10 §3）：应用重启后把未完成任务置 FAILED，允许用户重试，避免静默永久等待。 */
@Component
public class AiTaskRecovery implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AiTaskRecovery.class);

    private final AiTaskRepository taskRepository;

    public AiTaskRecovery(AiTaskRepository taskRepository) {
        this.taskRepository = taskRepository;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        long count = taskRepository.markUnfinishedFailed(ErrorCode.AI_PROVIDER_UNAVAILABLE.name(), Instant.now());
        if (count > 0) {
            log.info("启动恢复：{} 个未完成 AI 任务已置 FAILED", count);
        }
    }
}
