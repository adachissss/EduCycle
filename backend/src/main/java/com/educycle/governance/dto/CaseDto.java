package com.educycle.governance.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;
import java.util.List;

/** 案件接口 DTO（06 §2）。 */
public final class CaseDto {

    /** POST /cases 举报/发起纠纷 */
    public record CreateRequest(
            @jakarta.validation.constraints.NotBlank String kind,
            @jakarta.validation.constraints.NotBlank String targetType,
            @jakarta.validation.constraints.NotNull Long targetId,
            @jakarta.validation.constraints.NotBlank String reasonType,
            String description,
            List<Long> evidenceFileIds) {
    }

    public record CreateResponse(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String status) {
    }

    public record UserBrief(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String nickname) {
    }

    public record OrderBrief(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String orderNo,
            String stage) {
    }

    /** 我的案件 / 学生端列表项 */
    public record ListItem(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String kind,
            String reasonType,
            String status,
            String refType,
            String refId,
            String orderId,
            String reporterId,
            String reporterName,
            String description,
            Instant createdAt) {
    }

    /** 案件详情（学生端） */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DetailResponse(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String kind,
            String targetType,
            String targetId,
            String reasonType,
            String description,
            String status,
            String result,
            UserBrief reporter,
            UserBrief targetUser,
            OrderBrief order,
            List<Long> evidence,
            Instant createdAt,
            Instant resolvedAt) {
    }

    /** 后台列表项（含证据计数） */
    public record AdminListItem(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String kind,
            String reasonType,
            String status,
            String refType,
            String refId,
            String orderId,
            @JsonSerialize(using = ToStringSerializer.class) Long reporterId,
            String reporterName,
            @JsonSerialize(using = ToStringSerializer.class) Long targetUserId,
            String targetUserName,
            String description,
            long evidenceCount,
            Instant createdAt) {
    }

    public record SanctionBrief(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String level,
            String type,
            String reason,
            String status,
            Instant expiresAt,
            Instant effectiveAt) {
    }

    public record AppealBrief(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            @JsonSerialize(using = ToStringSerializer.class) Long sanctionId,
            String content,
            String status,
            String result,
            String reviewNote,
            Instant submittedAt) {
    }

    public record EventBrief(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String eventType,
            String fromStage,
            String toStage,
            String reason,
            Instant createdAt) {
    }

    /** 后台案件详情 */
    public record AdminDetailResponse(
            DetailResponse caseDetail,
            List<Long> evidence,
            List<SanctionBrief> sanctions,
            List<AppealBrief> appeals,
            List<EventBrief> orderEvents,
            List<Long> sanctionIds) {
    }

    /** POST /admin/cases/{id}/process */
    public record ProcessRequest(
            @jakarta.validation.constraints.NotBlank String status,
            String result) {
    }

    /** POST /admin/cases/{id}/sanction */
    public record IssueSanctionRequest(
            @jakarta.validation.constraints.NotBlank String level,
            List<String> sanctionTypes,
            @jakarta.validation.constraints.NotBlank String reason,
            Integer durationDays) {
    }

    private CaseDto() {
    }
}
