package com.educycle.ai.prompt;

import com.educycle.ai.domain.AiFlowType;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * 提示词配置（10 §4）：每流程一个 markdown 模板，配置标识 = 文件名，
 * 启动时一次性加载；缺失即启动失败。
 */
@Component
public class AiPromptStore {

    private final Map<String, String> prompts = new HashMap<>();

    public AiPromptStore() {
        for (AiFlowType flowType : AiFlowType.values()) {
            prompts.put(flowType.promptKey(), load(flowType.promptKey()));
        }
    }

    private static String load(String key) {
        ClassPathResource resource = new ClassPathResource("ai/prompts/" + key);
        try (InputStream in = resource.getInputStream()) {
            return StreamUtils.copyToString(in, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("AI 提示词缺失: " + key, e);
        }
    }

    public String prompt(String key) {
        String prompt = prompts.get(key);
        if (prompt == null) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "AI 提示词配置缺失");
        }
        return prompt;
    }
}
