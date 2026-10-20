package com.educycle.governance.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;
import java.util.List;

/** 申诉接口 DTO（06 §2）。 */
public final class AppealDto {

    /** POST /sanctions/{id}/appeals */
    public record SubmitRequest(
            @jakarta.validation.constraints.NotBlank String content,
            List<Long> evidenceFileIds) {
    }

    public record SubmitResponse(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String status,
            Instant reviewDueAt) {
    }

    /** 后台列表项 */
    public record AdminListItem(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            @JsonSerialize(using = ToStringSerializer.class) String userId,
            String userName,
            String userNickname,
            String sanctionLevel,
            String sanctionType,
            String sanctionReason,
            String content,
            List<Long> evidenceFileIds,
            Instant submittedAt,
            Instant reviewDueAt,
            boolean overdue,
            String status) {
    }

    /** 减轻参数（REDUCED 时） */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Reduced(
            String level,
            List<String> sanctionTypes,
            Integer durationDays) {
    }

    /** POST /admin/appeals/{id}/review */
    public record ReviewRequest(
            @jakarta.validation.constraints.NotBlank String result,
            String note,
            Reduced reduced) {
    }

    private AppealDto() {
    }
}
