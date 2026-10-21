package com.educycle.ledger.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;

/** 台账接口 DTO（07 §2）。金额单位：分。 */
public final class LedgerDto {

    private LedgerDto() {
    }

    /** 手工录入成本：direction 固定 EXPENSE；INCOME 只能由服务费款项确认产生。 */
    public record ExpenseRequest(
            @NotBlank @Size(min = 1, max = 64) String itemName,
            @NotNull @Positive Long amountCents,
            @JsonSerialize(using = ToStringSerializer.class) Long orderId,
            @NotNull @JsonSerialize(using = ToStringSerializer.class) Long providerId,
            @NotNull @JsonSerialize(using = ToStringSerializer.class) Long payeeId,
            @JsonSerialize(using = ToStringSerializer.class) Long evidenceFileId,
            String note) {
    }

    public record ServiceItem(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String itemName,
            String direction,
            Long amountCents,
            @JsonSerialize(using = ToStringSerializer.class) String orderNo,
            @JsonSerialize(using = ToStringSerializer.class) String fundId,
            String providerNickname,
            String payeeNickname,
            String confirmedByNickname,
            @JsonSerialize(using = ToStringSerializer.class) String evidenceFileId,
            String note,
            Instant createdAt) {
    }

    public record FundItem(
            String orderNo,
            @JsonSerialize(using = ToStringSerializer.class) String fundId,
            String type,
            Long amountCents,
            String payerNickname,
            String payeeNickname,
            String settlement,
            String dueContext,
            Instant payerDeclaredAt,
            Instant payeeConfirmedAt,
            String note) {
    }
}
