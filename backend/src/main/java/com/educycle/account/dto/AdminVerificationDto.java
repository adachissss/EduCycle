package com.educycle.account.dto;

import com.educycle.account.domain.CampusVerification;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;

/** 认证审核 DTO（02 §2.4）。 */
public final class AdminVerificationDto {

    private AdminVerificationDto() {
    }

    /** 待审列表项：含用户信息。 */
    public record Item(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            @JsonSerialize(using = ToStringSerializer.class) Long userId,
            String username,
            String nickname,
            String fullName,
            String studentNo,
            @JsonSerialize(using = ToStringSerializer.class) Long proofFileId,
            Instant submittedAt) {

        public static Item of(CampusVerification v, String username, String nickname) {
            return new Item(v.getId(), v.getUserId(), username, nickname, v.getFullName(),
                    v.getStudentNo(), v.getProofFileId(), v.getSubmittedAt());
        }
    }

    public record RejectRequest(@jakarta.validation.constraints.NotBlank
                                @jakarta.validation.constraints.Size(max = 255) String reason) {
    }
}
