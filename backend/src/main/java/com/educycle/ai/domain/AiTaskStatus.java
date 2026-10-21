package com.educycle.ai.domain;

import java.util.Locale;
import java.util.Optional;

/** AI 任务状态（10 §3）：PENDING → PROCESSING → SUCCEEDED / FAILED。 */
public enum AiTaskStatus {
    PENDING, PROCESSING, SUCCEEDED, FAILED;

    public static Optional<AiTaskStatus> from(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(AiTaskStatus.valueOf(name.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
