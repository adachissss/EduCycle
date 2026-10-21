package com.educycle.ai.flow;

import com.educycle.ai.domain.AiFlowType;
import com.educycle.infrastructure.web.CurrentUser;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.Map;

/**
 * 五类 AI 流程统一接口（10 §4）：输入校验与对象归属、模型上下文构建、输出流程级校验。
 * AI 只给建议：不直接修改交易状态、不下达处罚。
 */
public interface AiFlow {

    AiFlowType type();

    /**
     * 同步校验输入与对象归属，构建模型调用上下文。
     *
     * @throws com.educycle.infrastructure.error.BizException 入参或对象校验失败
     */
    AiFlowContext prepare(CurrentUser user, JsonNode input);

    /**
     * 流程级输出校验：枚举、文本长度、金额区间、候选边界（10 §2.4）。
     *
     * @throws com.educycle.infrastructure.error.BizException 校验失败（AI_INVALID_OUTPUT）
     * @return 规范化后的结构化输出（写入 ai_task.output）
     */
    Map<String, Object> validateOutput(ObjectNode root, AiFlowContext ctx);
}
