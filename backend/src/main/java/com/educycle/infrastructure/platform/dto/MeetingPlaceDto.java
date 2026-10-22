package com.educycle.infrastructure.platform.dto;

import com.educycle.infrastructure.platform.domain.MeetingPlace;

import java.time.Instant;

import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

/** 面交点响应。 */
public record MeetingPlaceDto(
        @JsonSerialize(using = ToStringSerializer.class) Long id,
        String name,
        String area,
        String note,
        boolean active,
        Instant createdAt) {

    public static MeetingPlaceDto from(MeetingPlace p) {
        return new MeetingPlaceDto(p.getId(), p.getName(), p.getArea(), p.getNote(), p.getActive(), p.getCreatedAt());
    }
}
