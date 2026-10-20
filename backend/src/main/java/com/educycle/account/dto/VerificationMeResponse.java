package com.educycle.account.dto;

import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;

/** GET /verifications/me 响应（02 §2.3）。 */
public record VerificationMeResponse(
        String status,
        String fullName,
        String studentNoMasked,
        String reason,
        Instant submittedAt,
        Instant reviewedAt,
        @JsonSerialize(using = ToStringSerializer.class) Long proofFileId) {

    public static VerificationMeResponse unsubmitted() {
        return new VerificationMeResponse("UNVERIFIED", null, null, null, null, null, null);
    }
}
