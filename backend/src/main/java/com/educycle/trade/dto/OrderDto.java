package com.educycle.trade.dto;

import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 订单接口 DTO（05 §2）。金额单位：分。 */
public final class OrderDto {

    private OrderDto() {
    }

    public record QuoteRequest(
            @JsonSerialize(using = ToStringSerializer.class) Long itemId,
            String orderType,
            LocalDate startDate,
            Integer rentDays,
            @JsonSerialize(using = ToStringSerializer.class) Long meetingPlaceId,
            Instant meetingTime) {
    }

    public record FeeItem(String type, Long amountCents, String note, String dueContext) {
    }

    public record ItemBrief(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String title,
            List<Long> images,
            String conditionGrade,
            String flaws) {
    }

    public record OwnerBrief(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String nickname) {
    }

    public record QuoteResponse(
            Long unitPriceCents,
            Integer rentDays,
            Long baseRentCents,
            Long depositCents,
            List<FeeItem> fees,
            Long dueAtHandoverCents,
            Long dueAtReturnCents,
            LocalDate returnDueDate,
            ItemBrief item,
            OwnerBrief owner,
            Map<String, Object> notice) {
    }

    public record ExpectedTotals(
            Long dueAtHandoverCents,
            Long dueAtReturnCents,
            Long depositCents) {
    }

    public record CreateRequest(
            @JsonSerialize(using = ToStringSerializer.class) Long itemId,
            String orderType,
            LocalDate startDate,
            Integer rentDays,
            @JsonSerialize(using = ToStringSerializer.class) Long meetingPlaceId,
            Instant meetingTime,
            ExpectedTotals expectedTotals,
            @JsonSerialize(using = ToStringSerializer.class) Long sourceDemandId,
            String idempotencyKey) {
    }

    public record CreateResponse(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String orderNo,
            String stage,
            Instant responseDeadlineAt,
            boolean created) {
    }

    public record UserBrief(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String nickname) {
    }

    public record ListItem(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String orderNo,
            String orderType,
            String stage,
            Boolean disputeFlag,
            @JsonSerialize(using = ToStringSerializer.class) String itemId,
            String itemTitle,
            String itemImage,
            UserBrief counterparty,
            Long totalCents,
            Instant createdAt,
            Instant updatedAt,
            Instant responseDeadlineAt) {
    }

    public record DetailItem(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String title,
            String image,
            String categoryName) {
    }

    public record Amounts(
            Long unitPriceCents,
            Integer rentDays,
            Long baseRentCents,
            Long depositCents,
            List<FeeItem> fees,
            Long totalCents) {
    }

    public record Schedule(
            LocalDate startDate,
            LocalDate returnDueDate,
            String meetingPlace,
            Instant meetingTime,
            String returnMeetingPlace,
            Instant returnMeetingTime) {
    }

    public record FundItem(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String type,
            Long amountCents,
            String settlement,
            String dueContext,
            String againstFundId,
            String note,
            Boolean disputed,
            boolean payerDeclared,
            boolean payeeConfirmed) {
    }

    public record ChangeItem(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String type,
            String status,
            String proposedBy,
            @JsonSerialize(using = ToStringSerializer.class) String proposedById,
            /** 提议内容（按 type 解析：CANCEL reason / RESCHEDULE 面交点+时间 / RETURN_SCHEDULE 归还安排 / AMOUNT_ADJUST 款项字段）。 */
            Map<String, Object> proposal,
            /** 拒绝原因（REJECTED 时）。 */
            String responseNote,
            Instant createdAt) {
    }

    public record HandoverItem(
            String kind,
            Integer revision,
            String status,
            String submittedBy,
            String itemState,
            Instant createdAt) {
    }

    public record EventItem(String type, Instant at, String actorId) {
    }

    public record DetailResponse(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String orderNo,
            String orderType,
            String stage,
            Boolean disputeFlag,
            /** 来源求租需求（08 §3）：由需求发起的订单可追溯来源。 */
            @JsonSerialize(using = ToStringSerializer.class) Long sourceDemandId,
            /** 来源商品会话（租赁约定）。 */
            @JsonSerialize(using = ToStringSerializer.class) Long sourceConversationId,
            /** 订单会话（确认后创建）。 */
            @JsonSerialize(using = ToStringSerializer.class) Long orderConversationId,
            /** 待响应截止时间（其余阶段为 null）。 */
            Instant responseDeadlineAt,
            DetailItem item,
            UserBrief buyer,
            UserBrief owner,
            Amounts amounts,
            Schedule schedule,
            List<FundItem> funds,
            List<HandoverItem> handovers,
            List<ChangeItem> changes,
            List<EventItem> timeline,
            List<String> allowedActions) {
    }
}
