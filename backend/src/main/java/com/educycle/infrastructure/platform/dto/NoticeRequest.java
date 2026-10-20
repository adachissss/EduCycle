package com.educycle.infrastructure.platform.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 发布须知版本请求。 */
public record NoticeRequest(
        @NotBlank @Size(max = 128) String title,
        @NotBlank String content) {
}
