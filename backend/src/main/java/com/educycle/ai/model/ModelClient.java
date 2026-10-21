package com.educycle.ai.model;

/**
 * 统一模型适配接口（10 §2）：文本 + 图片（base64 data URL）+ JSON 结构化输出。
 * 失败抛 {@link com.educycle.infrastructure.error.BizException}，错误码为稳定业务码（10 §2.5）。
 */
public interface ModelClient {

    ModelResult chat(ModelRequest request);
}
