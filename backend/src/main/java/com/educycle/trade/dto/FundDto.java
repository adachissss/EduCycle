package com.educycle.trade.dto;

import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;

/** 款项接口 DTO（05 §3.6）。 */
public final class FundDto {

    private FundDto() {
    }

    public record Item(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String fundType,
            Long amountCents,
            String payerId,
            String payeeId,
            String settlement,
            String dueContext,
            String againstFundId,
            String note,
            Boolean disputed,
            boolean payerDeclared,
            boolean payeeConfirmed,
            Instant createdAt) {
    }

    public record AddRequest(
            String fundType,
            Long amountCents,
            String payerId,
            String payeeId,
            String settlement,
            String note,
            String againstFundId) {
    }

    public record NoteAction(String note) {
    }
}
