package com.educycle.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 提交校园认证（02 §2.3）。 */
public record VerificationSubmitRequest(
        @NotBlank @Size(max = 32) String fullName,
        @NotBlank @Size(max = 32) String studentNo,
        @NotNull Long proofFileId) {
}
