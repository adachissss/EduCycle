package com.educycle.infrastructure.web;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;

/** 统一错误响应体（00-overview §4）。details 为可选结构化字段（如验证码要求），为空时不输出。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiError(String code, String message, String traceId, Map<String, Object> details) {

    public ApiError(String code, String message, String traceId) {
        this(code, message, traceId, null);
    }
}
