package com.educycle.governance.dto;

import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;
import java.util.List;

/** 处罚接口 DTO（06 §2）。 */
public final class SanctionDto {

    public record SanctionItem(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String level,
            String type,
            String reason,
            Instant effectiveAt,
            Instant expiresAt) {
    }

    /** GET /sanctions/me：active + 30 天内非生效 */
    public record MeResponse(List<SanctionItem> active, List<SanctionItem> recent) {
    }

    /** 后台列表项 */
    public record AdminListItem(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            @JsonSerialize(using = ToStringSerializer.class) String userId,
            String userName,
            String level,
            String type,
            String reason,
            String status,
            Instant effectiveAt,
            Instant expiresAt,
            @JsonSerialize(using = ToStringSerializer.class) String caseId,
            Instant createdAt) {
    }

    /** POST /admin/sanctions/{id}/lift */
    public record LiftRequest(@jakarta.validation.constraints.NotBlank String reason) {
    }

    private SanctionDto() {
    }
}
