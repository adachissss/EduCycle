package com.educycle.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 一次性凭据重置密码请求（02 §2.1）。 */
public record RecoveryApplyRequest(@NotBlank String credential, @NotBlank @Size(min = 8, max = 64) String newPassword) {
}
