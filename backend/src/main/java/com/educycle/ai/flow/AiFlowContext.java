package com.educycle.ai.flow;

import com.educycle.ai.domain.AiRefType;

import java.util.List;
import java.util.Map;

/**
 * 流程准备结果（10 §1/§4）：提示词配置标识、脱敏后的业务输入、图片（data URL）、
 * 关联对象与最小输入摘要（不含身份证明与完整聊天）。
 */
public record AiFlowContext(
        String promptKey,
        String userText,
        List<String> imageDataUrls,
        int maxTokens,
        AiRefType refType,
        Long refId,
        Map<String, Object> inputSummary) {

    public AiFlowContext(String promptKey, String userText, List<String> imageDataUrls, int maxTokens) {
        this(promptKey, userText, imageDataUrls, maxTokens, null, null, Map.of());
    }
}
