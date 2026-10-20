package com.educycle.infrastructure.platform.dto;

import com.educycle.infrastructure.platform.domain.Notice;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;

/** 交易须知版本响应。 */
public record NoticeDto(
        @JsonSerialize(using = ToStringSerializer.class) Long id,
        String title,
        String content,
        boolean isCurrent,
        @JsonSerialize(using = ToStringSerializer.class) Long publishedBy,
        Instant publishedAt) {

    public static NoticeDto from(Notice n) {
        return new NoticeDto(n.getId(), n.getTitle(), n.getContent(), n.getIsCurrent(),
                n.getPublishedBy(), n.getPublishedAt());
    }
}
