package com.educycle.demand.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 求租需求接口 DTO（08 §2）。金额单位：分。 */
public final class DemandDto {

    private DemandDto() {
    }

    /** 发布 / 修改共用字段；submit=true 发布即进审核。 */
    public record CreateRequest(
            @NotBlank @Size(min = 1, max = 80) String title,
            @Size(max = 500) String purpose,
            @NotNull @JsonSerialize(using = ToStringSerializer.class) Long categoryId,
            @NotNull LocalDate startDate,
            @NotNull LocalDate returnDate,
            @NotNull @Positive Long maxDailyRentCents,
            Map<String, String> requiredAttrs,
            Long depositBudgetCents,
            @JsonSerialize(using = ToStringSerializer.class) Long meetingPlaceId,
            /** 自定义面交点偏好（≤ 40 字）；与 meetingPlaceId 二选一，id 优先。 */
            @Size(max = 40) String meetingPlaceText,
            Boolean submit) {
    }

    public record CreateResponse(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String status) {
    }

    public record Publisher(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String nickname,
            @JsonSerialize(using = ToStringSerializer.class) String avatarFileId) {
    }

    public record ListItem(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String title,
            @JsonSerialize(using = ToStringSerializer.class) String categoryId,
            String categoryName,
            LocalDate startDate,
            LocalDate returnDate,
            Long maxDailyRentCents,
            Map<String, String> requiredAttrs,
            Publisher publisher,
            Instant createdAt) {
    }

    public record DetailResponse(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String title,
            String purpose,
            @JsonSerialize(using = ToStringSerializer.class) String categoryId,
            String categoryName,
            LocalDate startDate,
            LocalDate returnDate,
            Long maxDailyRentCents,
            Map<String, String> requiredAttrs,
            Long depositBudgetCents,
            @JsonSerialize(using = ToStringSerializer.class) Long meetingPlaceId,
            String meetingPlaceText,
            String meetingPlaceName,
            Instant expiresAt,
            String status,
            String reviewReason,
            Publisher publisher,
            Instant createdAt) {
    }

    /** 候选商品（08 §2.1 规则匹配）：硬条件已过滤；unmet 仅提示不拦截。 */
    public record MatchCandidate(
            @JsonSerialize(using = ToStringSerializer.class) String itemId,
            String title,
            List<String> images,
            Long dailyRentCents,
            Long depositCents,
            List<String> matchReasons,
            List<String> unmet) {
    }

    public record MatchResponse(List<MatchCandidate> candidates, int count) {
    }

    /** 管理端详情（审核 Drawer；含审核信息与有效期）。 */
    public record AdminDetailResponse(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String title,
            String purpose,
            @JsonSerialize(using = ToStringSerializer.class) String categoryId,
            String categoryName,
            LocalDate startDate,
            LocalDate returnDate,
            Long maxDailyRentCents,
            Map<String, String> requiredAttrs,
            Long depositBudgetCents,
            String meetingPlaceName,
            Instant expiresAt,
            String status,
            String reviewReason,
            String reviewerName,
            Instant reviewedAt,
            Publisher publisher,
            Instant createdAt) {
    }

    public record AdminListItem(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String title,
            String categoryName,
            LocalDate startDate,
            LocalDate returnDate,
            Long maxDailyRentCents,
            String status,
            String reviewReason,
            String publisherNickname,
            Instant createdAt) {
    }

    public record RejectRequest(@NotBlank @Size(max = 255) String reason) {
    }

    public record CloseRequest(Boolean resolved) {
    }

    // —— 求租反向联系（物主主动联系求租者） ——

    /** POST /demands/{id}/contact：itemId 可选（不带商品先聊；已有联系时可用于升级为商品会话）。 */
    public record ContactRequest(
            @JsonSerialize(using = ToStringSerializer.class) Long itemId,
            @Size(max = 500) String message) {
    }

    /** 联系结果：conversationId 为建立/复用的商品会话，contactId 为联系记录。 */
    public record ContactResponse(
            @JsonSerialize(using = ToStringSerializer.class) String conversationId,
            @JsonSerialize(using = ToStringSerializer.class) String contactId) {
    }

    /** GET /demands/{id}/contacts：物主回应用户与商品摘要。 */
    public record ContactItem(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            Publisher owner,
            ContactItemRef item,
            @JsonSerialize(using = ToStringSerializer.class) String conversationId,
            String status,
            @JsonSerialize(using = ToStringSerializer.class) String orderId,
            Instant createdAt) {
    }

    public record ContactItemRef(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String title,
            @JsonSerialize(using = ToStringSerializer.class) String image,
            Long dailyRentCents) {
    }
}
