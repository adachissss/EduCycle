package com.educycle.messaging.dto;

import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;

/** 通知接口 DTO（04 §2.1）。 */
public final class NotificationDto {

    public record Item(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String eventType,
            String refType,
            @JsonSerialize(using = ToStringSerializer.class) Long refId,
            String title,
            String body,
            Instant readAt,
            Instant createdAt) {
    }

    public record UnreadCountResponse(long count) {
    }

    private NotificationDto() {
    }
}
