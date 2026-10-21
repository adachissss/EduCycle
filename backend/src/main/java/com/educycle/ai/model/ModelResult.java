package com.educycle.ai.model;

/** 模型调用结果：仅取 choices[0].message.content 与 finish_reason（10 §2.4）。 */
public record ModelResult(String content, String finishReason, String providerRequestId) {
}
