package com.educycle.reporting.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** 评价接口 DTO（09 §2）。 */
public final class ReviewDto {

    private ReviewDto() {
    }

    public record CreateRequest(
            @NotNull @Min(1) @Max(5) Integer score,
            @Size(max = 200) String content) {
    }

    public record CreateResponse(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            @JsonSerialize(using = ToStringSerializer.class) String orderId,
            @JsonSerialize(using = ToStringSerializer.class) String reviewerId,
            @JsonSerialize(using = ToStringSerializer.class) String targetId,
            Integer score,
            String content,
            String status,
            Instant createdAt) {
    }

    /** 订单评价（参与者与后台，09 §2.1）。 */
    public record OrderReviewItem(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String reviewerNickname,
            Integer score,
            String content,
            String status,
            Instant createdAt) {
    }

    public record OrderReviewPage(List<OrderReviewItem> items, int page, int size, long total) {
    }

    /** 用户公开评价（09 §2.1）：仅 VISIBLE；avgScore/count 为全量口径。 */
    public record PublicReviewItem(
            Integer score,
            String content,
            Instant createdAt,
            String orderType) {
    }

    public record PublicReviewPage(
            List<PublicReviewItem> items,
            double avgScore,
            long count,
            int page,
            int size) {
    }

    /** 后台评价列表（09 §2.2）。 */
    public record AdminListItem(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            @JsonSerialize(using = ToStringSerializer.class) String orderId,
            String orderNo,
            String reviewerNickname,
            String targetNickname,
            Integer score,
            String content,
            String status,
            Instant createdAt) {
    }

    public record AdminReviewPage(List<AdminListItem> items, int page, int size, long total) {
    }

    public record HideRequest(@Size(max = 255) String reason) {
    }
}
