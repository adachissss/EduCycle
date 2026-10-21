package com.educycle.ai.model;

import java.util.List;

/** 模型调用请求：提示词配置标识（文件名）+ 脱敏后的业务输入 + 图片 + max_tokens。 */
public record ModelRequest(String promptKey, String userText, List<String> imageDataUrls, int maxTokens) {

    public ModelRequest(String promptKey, String userText, int maxTokens) {
        this(promptKey, userText, List.of(), maxTokens);
    }
}
