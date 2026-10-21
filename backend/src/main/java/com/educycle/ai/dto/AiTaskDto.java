package com.educycle.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.Map;

/** AI 任务接口 DTO（10 §4 统一接口 + §3 后台监控）。 */
public final class AiTaskDto {

    private AiTaskDto() {
    }

    /** 创建任务请求：refType/refId 由服务端按流程推导，请求体可不传。 */
    public record Request(@NotBlank String flowType, String refType, Long refId,
                          @NotNull JsonNode input) {
    }

    /** 202 响应。 */
    public record Created(String taskId, String status) {
    }

    /** 任务详情（仅发起人）：error 为稳定业务错误码。 */
    public record Detail(String id, String flowType, String status, Map<String, Object> output,
                         String error, Integer durationMs, Instant createdAt, Instant finishedAt) {
    }

    /** 后台监控列表行。 */
    public record AdminItem(String id, String flowType, String initiatorId, String refType, String refId,
                            String promptConfigKey, String modelId, String status, String error,
                            Integer durationMs, Map<String, Object> inputSummary, Map<String, Object> output,
                            Instant createdAt, Instant finishedAt) {
    }
}
