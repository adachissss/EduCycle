package com.educycle.account.dto;

import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;

/** POST /verifications 提交响应（02 §2.3）：完整状态见 GET /verifications/me。 */
public record VerificationSubmitResponse(
        @JsonSerialize(using = ToStringSerializer.class) Long id,
        String status,
        Instant submittedAt) {
}
