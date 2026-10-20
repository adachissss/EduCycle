package com.educycle.infrastructure.platform.dto;

import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;

/** 审计日志列表项（01 §2.2）。 */
public record AuditLogDto(
        @JsonSerialize(using = ToStringSerializer.class) Long id,
        ActorDto actor,
        String action,
        String targetType,
        @JsonSerialize(using = ToStringSerializer.class) Long targetId,
        String reason,
        Instant createdAt) {

    public record ActorDto(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String nickname) {
    }
}
