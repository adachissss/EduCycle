package com.educycle.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 注册请求（02 §2.1：不接收 role 字段）。 */
public record RegisterRequest(
        @NotBlank @Size(min = 3, max = 32)
        @Pattern(regexp = "[a-zA-Z0-9_]+", message = "仅允许字母、数字与下划线") String username,
        @NotBlank @Size(min = 8, max = 64) String password,
        @NotBlank @Size(min = 1, max = 32) String nickname) {
}
