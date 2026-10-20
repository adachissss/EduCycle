package com.educycle.infrastructure.web;

/** 统一错误响应体（00-overview §4）。 */
public record ApiError(String code, String message, String traceId) {
}
