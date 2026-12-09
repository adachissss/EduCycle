package com.educycle.ai.service;

import com.educycle.ai.dto.AiFlowOutput;

/** 交接业务读取最近成功的 AI 建议。 */
public interface AiSuggestionService {

    AiFlowOutput.HandoverChecklist latestHandoverChecklist(long itemId, String handoverKind);
}
