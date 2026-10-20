package com.educycle.catalog.dto;

import com.educycle.catalog.domain.ConditionGrade;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/** 商品发布/编辑/上下架请求（03 §2.1）。 */
public final class ItemRequests {

    /** POST /items 发布。缺省字段取默认值（描述空、押金 0、服务费 0）。 */
    public record PublishRequest(
            @NotNull Long categoryId,
            @NotBlank @Size(max = 80) String title,
            @Size(max = 2000) String description,
            @NotNull ConditionGrade conditionGrade,
            @Size(max = 500) String flaws,
            @Size(max = 20) List<@Size(max = 64) String> accessories,
            @Size(max = 9) List<@NotNull Long> imageFileIds,
            Map<String, String> attrs,
            @NotNull Boolean forSale,
            Long salePriceCents,
            @NotNull Boolean forRent,
            Long dailyRentCents,
            Long depositCents,
            Integer minRentDays,
            Integer maxRentDays,
            Long serviceFeeCents,
            @Size(max = 128) String serviceFeeNote,
            @NotNull Boolean submit) {
    }

    /** PATCH /items/{id} 编辑：部分字段，缺省不变更。 */
    public record EditRequest(
            Long categoryId,
            @Size(min = 1, max = 80) String title,
            @Size(max = 2000) String description,
            @Size(max = 500) String flaws,
            @Size(max = 20) List<@Size(max = 64) String> accessories,
            @Size(max = 9) List<@NotNull Long> imageFileIds,
            Map<String, String> attrs,
            Boolean forSale,
            Long salePriceCents,
            Boolean forRent,
            Long dailyRentCents,
            Long depositCents,
            Integer minRentDays,
            Integer maxRentDays,
            Long serviceFeeCents,
            @Size(max = 128) String serviceFeeNote) {
    }

    /** POST /items/{id}/shelf 上下架。 */
    public record ShelfRequest(@NotNull Boolean on) {
    }

    private ItemRequests() {
    }
}
