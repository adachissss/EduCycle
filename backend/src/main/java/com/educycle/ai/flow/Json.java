package com.educycle.ai.flow;

import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import tools.jackson.databind.ObjectMapper;

/** 模型输入构建小工具。 */
final class Json {

    static final ObjectMapper MAPPER = new ObjectMapper();

    private Json() {
    }

    /** 模型输入序列化为 JSON 文本（10 §2.3：业务输入以结构化 JSON 提供）。 */
    static String stringify(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (Exception e) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "AI 输入构建失败");
        }
    }
}
