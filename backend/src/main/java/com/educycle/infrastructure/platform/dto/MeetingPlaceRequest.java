package com.educycle.infrastructure.platform.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 面交点创建/修改请求（修改时字段可选）。 */
public record MeetingPlaceRequest(
        @NotBlank @Size(min = 1, max = 64) String name,
        @Size(max = 128) String area,
        @Size(max = 255) String note) {
}
