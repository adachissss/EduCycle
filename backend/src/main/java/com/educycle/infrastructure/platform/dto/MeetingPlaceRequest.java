package com.educycle.infrastructure.platform.dto;

import jakarta.validation.constraints.Size;

/** 面交点创建/修改请求（全部可选；创建时 name 必填由服务层校验）。 */
public record MeetingPlaceRequest(
        @Size(min = 1, max = 64) String name,
        @Size(max = 128) String area,
        @Size(max = 255) String note) {
}
