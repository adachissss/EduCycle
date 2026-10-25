package com.educycle.catalog.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** 商品响应 DTO（03 §2.1）。ID 字符串化，金额单位分。 */
public final class ItemDto {

    /** 学生端列表项（03 §2.1 GET /items）。 */
    public record ListItem(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String title,
            List<String> images,
            @JsonSerialize(using = ToStringSerializer.class) Long categoryId,
            String categoryName,
            String conditionGrade,
            boolean forSale,
            Long salePriceCents,
            boolean forRent,
            Long dailyRentCents,
            String availability,
            Owner owner) {
    }

    /** 我的商品项（03 §2.1 GET /items/mine，含审核状态与完整图片）。 */
    public record MineItem(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String title,
            List<String> images,
            @JsonSerialize(using = ToStringSerializer.class) Long categoryId,
            String categoryName,
            String conditionGrade,
            boolean forSale,
            Long salePriceCents,
            boolean forRent,
            Long dailyRentCents,
            String availability,
            String reviewStatus,
            String reviewReason,
            Owner owner,
            /** 占用本商品的订单（OCCUPIED/RENTING_OUT 时非空；待确认租赁约定不占用商品）。 */
            @JsonSerialize(using = ToStringSerializer.class) Long occupyingOrderId) {
    }

    /**
     * 商品详情（03 §2.1 GET /items/{id}）。
     * reviewStatus/reviewReason 仅物主与后台视角返回（NON_NULL 省略公开视角字段）。
     */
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
            Owner owner,
            String reviewStatus,
            String reviewReason) {
    }

    /** 物主摘要；rating 由评价模块（09）提供，未实现期间为 null。 */
    public record Owner(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String nickname,
            @JsonSerialize(using = ToStringSerializer.class) Long avatarFileId,
            Rating rating) {

        public static Owner of(Long id, String nickname, Long avatarFileId) {
            return new Owner(id, nickname, avatarFileId, null);
        }
    }

    public record Rating(String avgScore, long count) {
    }

    /** 发布/提交审核响应（201/200 {id, reviewStatus}）。 */
    public record PublishResult(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String reviewStatus) {
    }

    /** 编辑响应。 */
    public record EditResult(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String reviewStatus,
            String availability) {
    }

    /** 上下架响应。 */
    public record ShelfResult(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String availability) {
    }

    private ItemDto() {
    }
}
