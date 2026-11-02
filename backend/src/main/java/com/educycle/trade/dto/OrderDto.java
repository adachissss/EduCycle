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
            /** 面交处理金额（SALE=最终价；RENTAL=总租金+押金），线下处理。 */
            Long totalCents) {
    }

    public record Schedule(
            LocalDate startDate,
            LocalDate returnDueDate,
            @JsonSerialize(using = ToStringSerializer.class) Long meetingPlaceId,
            String meetingPlace,
            Instant meetingTime,
            @JsonSerialize(using = ToStringSerializer.class) Long returnMeetingPlaceId,
            String returnMeetingPlace,
            Instant returnMeetingTime) {
    }

    /** 约定成交依据（来自下单快照，不被后续编辑覆盖）。 */
    public record Agreement(
            int revision,
            boolean ownerConfirmed,
            boolean buyerConfirmed,
            boolean locked,
            @JsonSerialize(using = ToStringSerializer.class) Long listPriceCents,
            @JsonSerialize(using = ToStringSerializer.class) Long finalPriceCents,
            @JsonSerialize(using = ToStringSerializer.class) Long baseRentCents,
            @JsonSerialize(using = ToStringSerializer.class) Long depositCents,
            @JsonSerialize(using = ToStringSerializer.class) Long dueAtHandoverCents,
            @JsonSerialize(using = ToStringSerializer.class) Long dueAtReturnCents,
            String agreementNote) {
    }

    public record ChangeItem(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String type,
            String status,
            String proposedBy,
            @JsonSerialize(using = ToStringSerializer.class) String proposedById,
            /** 提议内容（按 type 解析：当前仅 CANCEL reason）。 */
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
            /** 线下款项处理声明（RETURN 含押金退还/扣减）。 */
            Map<String, Object> settlementSummary,
            Instant createdAt) {
    }

    public record EventItem(String type, Instant at, String actorId) {
    }

    /** 来源求租摘要（订单详情可回溯需求）。 */
    public record SourceDemandRef(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String title,
            String status) {
    }

    public record DetailResponse(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String orderNo,
            String orderType,
            String stage,
            Boolean disputeFlag,
            /** 来源求租需求（08 §3）：由需求发起的订单可追溯来源。 */
            @JsonSerialize(using = ToStringSerializer.class) Long sourceDemandId,
            /** 来源求租摘要（无则 null）。 */
            SourceDemandRef sourceDemand,
            /** 来源商品会话：协商、约定、交接、归还、评价入口均在该会话。 */
            @JsonSerialize(using = ToStringSerializer.class) Long sourceConversationId,
            /** 历史订单会话（新流程不再创建；旧数据兼容）。 */
            @JsonSerialize(using = ToStringSerializer.class) Long orderConversationId,
            /** 待确认截止时间（PENDING_RESPONSE 有效）。 */
            Instant responseDeadlineAt,
            DetailItem item,
            UserBrief buyer,
            UserBrief owner,
            /** 约定发起方（OWNER|BUYER）与用户 ID。 */
            @JsonSerialize(using = ToStringSerializer.class) Long initiatorId,
            String initiatedBy,
            Amounts amounts,
            Schedule schedule,
            Agreement agreement,
            List<HandoverItem> handovers,
            List<ChangeItem> changes,
            List<EventItem> timeline,
            List<String> allowedActions) {
    }
}
