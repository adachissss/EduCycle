package com.educycle.ai.model;

import com.educycle.ai.prompt.AiPromptStore;
import com.educycle.infrastructure.config.EduCycleProperties;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * DeepSeek 模型适配（10 §2.1~§2.5）：OpenAI 兼容 POST {base-url}/chat/completions，
 * 非流式 + JSON Output + 图像输入。429/500/503 最多重试 1 次（等待 500 ms）；
 * 供应商响应体、提示词与图片不写入任务记录与日志。
 */
@Component
public class DeepSeekModelClient implements ModelClient {

    private static final Logger log = LoggerFactory.getLogger(DeepSeekModelClient.class);
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String DEFAULT_MODEL = "deepseek-flash";
    private static final Duration RETRY_WAIT = Duration.ofMillis(500);

    private final RestClient restClient;
    private final EduCycleProperties props;
    private final AiPromptStore promptStore;

    public DeepSeekModelClient(RestClient aiModelRestClient, EduCycleProperties props,
                               AiPromptStore promptStore) {
        this.restClient = aiModelRestClient;
        this.props = props;
        this.promptStore = promptStore;
    }

    @Override
    public ModelResult chat(ModelRequest request) {
        EduCycleProperties.Ai ai = props.getAi();
        if (ai.getApiKey() == null || ai.getApiKey().isBlank()) {
            throw new BizException(ErrorCode.AI_NOT_CONFIGURED, friendlyMessage(ErrorCode.AI_NOT_CONFIGURED));
        }
        Map<String, Object> body = buildBody(request, ai);
        try {
            return callOnce(body);
        } catch (ProviderHttpError e) {
            if (e.status() == 429 || e.status() == 500 || e.status() == 503) {
                sleepMillis(RETRY_WAIT.toMillis());
                try {
                    return callOnce(body);
                } catch (ProviderHttpError e2) {
                    throw toBizException(e2);
                }
            }
            throw toBizException(e);
        }
    }

    /** 请求体（10 §2.2）：温度固定 0.2、JSON Output、reasoning_effort=none、非流式。 */
    private Map<String, Object> buildBody(ModelRequest request, EduCycleProperties.Ai ai) {
        String system = promptStore.prompt(request.promptKey()) + "\n只输出一个合法 JSON 对象。";
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", system));
        if (request.imageDataUrls().isEmpty()) {
            messages.add(Map.of("role", "user", "content", request.userText()));
        } else {
            List<Map<String, Object>> parts = new ArrayList<>();
            parts.add(Map.of("type", "text", "text", request.userText()));
            for (String url : request.imageDataUrls()) {
                parts.add(Map.of("type", "image_url", "image_url", Map.of("url", url, "detail", "low")));
            }
            messages.add(Map.of("role", "user", "content", parts));
        }
        String model = ai.getModel() == null || ai.getModel().isBlank() ? DEFAULT_MODEL : ai.getModel();
        return Map.of(
                "model", model,
                "messages", messages,
                "temperature", 0.2,
                "max_tokens", request.maxTokens(),
                "response_format", Map.of("type", "json_object"),
                "reasoning_effort", "none",
                "stream", false);
    }

    private ModelResult callOnce(Map<String, Object> body) {
        Map<?, ?> resp;
        try {
            resp = restClient.post().uri("/chat/completions").body(body).retrieve()
                    .onStatus(HttpStatusCode::isError, (req, res) -> {
                        throw new ProviderHttpError(res.getStatusCode().value(), providerRequestId(readBody(res)));
                    })
                    .body(Map.class);
        } catch (ResourceAccessException e) {
            log.warn("AI 模型请求连接/读取失败: {}", e.getMessage());
            throw new BizException(ErrorCode.AI_TIMEOUT, friendlyMessage(ErrorCode.AI_TIMEOUT));
        }
        if (resp == null) {
            throw new BizException(ErrorCode.AI_INVALID_OUTPUT, "AI 返回为空");
        }
        JsonNode root = MAPPER.valueToTree(resp);
        JsonNode choices = root.path("choices");
        if (!choices.isArray() || choices.isEmpty()) {
            throw new BizException(ErrorCode.AI_INVALID_OUTPUT, "AI 返回为空");
        }
        JsonNode choice = choices.get(0);
        JsonNode content = choice.path("message").path("content");
        String finishReason = choice.path("finish_reason").asText(null);
        if (!content.isTextual() || content.asText().isBlank()) {
            throw new BizException(ErrorCode.AI_INVALID_OUTPUT, "AI 返回内容为空");
        }
        if (!"stop".equals(finishReason)) {
            // finish_reason=length（截断）等不交给业务（10 §2.2）
            throw new BizException(ErrorCode.AI_INVALID_OUTPUT, "AI 输出被截断或异常结束");
        }
        return new ModelResult(content.asText(), finishReason, root.path("id").asText(null));
    }

    private BizException toBizException(ProviderHttpError e) {
        ErrorCode code = switch (e.status()) {
            case 400, 422 -> ErrorCode.AI_PROVIDER_REQUEST_ERROR;
            case 401 -> ErrorCode.AI_PROVIDER_AUTH_ERROR;
            case 402 -> ErrorCode.AI_PROVIDER_BILLING_ERROR;
            case 429 -> ErrorCode.AI_PROVIDER_RATE_LIMITED;
            default -> ErrorCode.AI_PROVIDER_UNAVAILABLE;
        };
        log.warn("AI 模型调用失败 status={} providerRequestId={}", e.status(), e.requestId());
        return new BizException(code, friendlyMessage(code));
    }

    static String friendlyMessage(ErrorCode code) {
        return switch (code) {
            case AI_NOT_CONFIGURED -> "AI 服务未配置，请改用手工方式";
            case AI_PROVIDER_REQUEST_ERROR -> "AI 请求失败，请稍后重试";
            case AI_PROVIDER_AUTH_ERROR -> "AI 服务鉴权失败，请联系管理员";
            case AI_PROVIDER_BILLING_ERROR -> "AI 服务暂不可用，请稍后重试";
            case AI_PROVIDER_RATE_LIMITED -> "AI 服务繁忙，请稍后重试";
            case AI_PROVIDER_UNAVAILABLE -> "AI 服务暂不可用，请稍后重试";
            case AI_TIMEOUT -> "AI 响应超时，请稍后重试";
            case AI_INVALID_OUTPUT -> "AI 结果无效，请重试";
            case AI_BUSY -> "AI 处理中，请稍后重试";
            default -> "服务异常，请稍后重试";
        };
    }

    private static void sleepMillis(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException(ErrorCode.AI_PROVIDER_UNAVAILABLE,
                    friendlyMessage(ErrorCode.AI_PROVIDER_UNAVAILABLE));
        }
    }

    private static String readBody(ClientHttpResponse response) {
        try (InputStream in = response.getBody()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static String providerRequestId(String errorBody) {
        try {
            JsonNode node = MAPPER.readTree(errorBody);
            String id = node.path("id").asText(null);
            if (id == null) {
                id = node.path("error").path("request_id").asText(null);
            }
            return id;
        } catch (Exception e) {
            return null;
        }
    }

    /** 供应商 HTTP 错误：状态码 + 供应商请求 ID（响应体不外泄，10 §2.5）。 */
    static final class ProviderHttpError extends RuntimeException {
        private final int status;
        private final String requestId;

        ProviderHttpError(int status, String requestId) {
            super("HTTP " + status);
            this.status = status;
            this.requestId = requestId;
        }

        int status() {
            return status;
        }

        String requestId() {
            return requestId;
        }
    }
}
