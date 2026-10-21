package com.educycle.ai.domain;

import java.util.Locale;
import java.util.Optional;

/**
 * 五类 AI 流程（10 §4）；提示词配置标识 = 文件名（resources/ai/prompts/）。
 */
public enum AiFlowType {
    PUBLISH_ASSIST("publish-assist.md", 800),
    DUAL_PRICING("dual-pricing.md", 500),
    DEMAND_MATCHING("demand-matching.md", 1200),
    CONTENT_REVIEW("content-review.md", 700),
    HANDOVER_CHECKLIST("handover-checklist.md", 600);

    private final String promptKey;
    /** max_tokens 按流程设上限（10 §2.2）。 */
    private final int maxTokens;

    AiFlowType(String promptKey, int maxTokens) {
        this.promptKey = promptKey;
        this.maxTokens = maxTokens;
    }

    public String promptKey() {
        return promptKey;
    }

    public int maxTokens() {
        return maxTokens;
    }

    public static Optional<AiFlowType> from(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(AiFlowType.valueOf(name.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
