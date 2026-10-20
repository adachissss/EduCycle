package com.educycle.catalog.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** 后台商品 DTO（03 §2.2）。 */
public final class AdminItemDto {

    /** 后台列表项（含审核状态、物主账号）。 */
    public record ListItem(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String title,
            @JsonSerialize(using = ToStringSerializer.class) Long categoryId,
            String categoryName,
            String conditionGrade,
            boolean forSale,
            Long salePriceCents,
            boolean forRent,
            Long dailyRentCents,
            String reviewStatus,
            String reviewReason,
            String availability,
            Instant createdAt,
            Instant publishedAt,
            List<String> images,
            Owner owner) {
    }

    public record Owner(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String username,
            String nickname,
            @JsonSerialize(using = ToStringSerializer.class) Long avatarFileId) {
    }

    /** 后台详情：学生端字段 + 物主账号 + 审核信息 + 关联订单数（05 前恒 0）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Detail(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String title,
            String description,
            String conditionGrade,
            String flaws,
            List<String> accessories,
            List<String> images,
            @JsonSerialize(using = ToStringSerializer.class) Long categoryId,
            String categoryName,
            Map<String, Object> attrs,
            boolean forSale,
            Long salePriceCents,
            boolean forRent,
            Long dailyRentCents,
            Long depositCents,
            Integer minRentDays,
            Integer maxRentDays,
            Long serviceFeeCents,
            String serviceFeeNote,
            String availability,
            Instant publishedAt,
            String ownerUsername,
            ItemDto.Owner owner,
            String reviewStatus,
            String reviewReason,
            @JsonSerialize(using = ToStringSerializer.class) Long reviewedBy,
            Instant reviewedAt,
            long relatedOrderCount) {
    }

    public record RejectRequest(@NotBlank @Size(max = 255) String reason) {
    }

    public record TakedownRequest(@NotBlank @Size(max = 255) String reason) {
    }

    private AdminItemDto() {
    }
}
