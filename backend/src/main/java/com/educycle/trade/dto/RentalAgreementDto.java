package com.educycle.trade.dto;

import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;
import com.educycle.infrastructure.web.PageResponse;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** 租赁约定接口 DTO（05 §3.5）。金额单位：分；约定金额由租客填写，服务端校验。 */
public final class RentalAgreementDto {

    private RentalAgreementDto() {
    }

    /** 试算请求：租客填写的约定条件，服务端计算应付金额。 */
    public record QuoteRequest(
            LocalDate startDate,
            Integer rentDays,
            Long baseRentCents,
            Long depositCents,
            @JsonSerialize(using = ToStringSerializer.class) Long meetingPlaceId,
            Instant meetingTime,
            String agreementNote,
            @JsonSerialize(using = ToStringSerializer.class) Long sourceDemandId) {
    }

    /** 提交请求：约定条件 + 确认金额 + 幂等键。 */
    public record SubmitRequest(
            LocalDate startDate,
            Integer rentDays,
            Long baseRentCents,
            Long depositCents,
            @JsonSerialize(using = ToStringSerializer.class) Long meetingPlaceId,
            Instant meetingTime,
            String agreementNote,
            @JsonSerialize(using = ToStringSerializer.class) Long sourceDemandId,
            OrderDto.ExpectedTotals expectedTotals,
            String idempotencyKey) {
    }

    /** 约定记录摘要（含当前状态与允许动作）。 */
    public record Summary(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String orderNo,
            String stage,
            Integer rentDays,
            LocalDate startDate,
            LocalDate returnDueDate,
            Long baseRentCents,
            Long depositCents,
            Long dueAtHandoverCents,
            String agreementNote,
            String meetingPlace,
            Instant meetingTime,
            Instant responseDeadlineAt,
            Instant createdAt,
            List<String> allowedActions) {
    }

    /** 约定列表：标准分页记录 + 当前待确认约定（无则 null）。 */
    public record ListResponse(
            PageResponse<Summary> records,
            Summary currentPending) {
    }
}
