package com.educycle.trade.dto;

import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;
import java.util.List;

/** 后台订单 DTO（05 §3.7）。 */
public final class OrderAdminDto {

    private OrderAdminDto() {
    }

    public record ListItem(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String orderNo,
            String orderType,
            String stage,
            Boolean disputeFlag,
            @JsonSerialize(using = ToStringSerializer.class) String itemId,
            String itemTitle,
            Long buyerId,
            String buyerName,
            Long ownerId,
            String ownerName,
            Long totalCents,
            Instant createdAt,
            Instant updatedAt) {
    }

    public record AbnormalCloseRequest(
            String reason,
            String itemWhereabouts,
            String itemAvailability,
            String fundSummary,
            List<Long> caseIds) {
    }
}
