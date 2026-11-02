package com.educycle.trade.dto;

import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** 交易约定接口 DTO（05 §3.5）。金额单位：分；约定由商品会话任一参与者发起。 */
public final class TradeAgreementDto {

    private TradeAgreementDto() {
    }

    /** 发送交易约定：ITEM 会话任一参与者（物主或买方）可发起。 */
    public record SendRequest(
            /** SALE | RENTAL；求租沟通会话固定 RENTAL。 */
            @jakarta.validation.constraints.NotBlank String orderType,
            /** 求租沟通会话必填：本次约定使用的商品（须为发起方所有）。ITEM 会话忽略。 */
            @JsonSerialize(using = ToStringSerializer.class) Long itemId,
            /** 出售最终价（分，> 0），缺省取商品标价。 */
            @JsonSerialize(using = ToStringSerializer.class) Long finalPriceCents,
            /** 租赁总租金（分，> 0），缺省取参考日租×租期。 */
            @JsonSerialize(using = ToStringSerializer.class) Long baseRentCents,
            /** 租赁押金（分，≥ 0），缺省取商品押金。 */
            @JsonSerialize(using = ToStringSerializer.class) Long depositCents,
            /** 租期（天，1–30），租赁必填。 */
            Integer rentDays,
            /** 起租日期 YYYY-MM-DD，租赁必填。 */
            LocalDate startDate,
            /** 面交地点：平台面交点 id 或自定义文本（meetingPlaceText）二选一，必填其一。 */
            @JsonSerialize(using = ToStringSerializer.class) Long meetingPlaceId,
            /** 自定义面交地点（≤ 40 字）；与 meetingPlaceId 互斥，id 优先。 */
            @jakarta.validation.constraints.Size(max = 40) String meetingPlaceText,
            /** 面交时间（ISO），必填。 */
            @jakarta.validation.constraints.NotNull Instant meetingTime,
            /** 归还地点，租赁可空（默认取面交地点）。 */
            @JsonSerialize(using = ToStringSerializer.class) Long returnMeetingPlaceId,
            /** 自定义归还地点（≤ 40 字）；留空则同面交地点。 */
            @jakarta.validation.constraints.Size(max = 40) String returnMeetingPlaceText,
            /** 归还时间，租赁可空（默认起租+租期日期的面交时刻）。 */
            Instant returnMeetingTime,
            String agreementNote,
            /** 来源求租需求（由需求匹配进入时携带）。 */
            @JsonSerialize(using = ToStringSerializer.class) Long sourceDemandId,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 64) String idempotencyKey) {
    }

    /** 修改约定：参与者均可；revision 为当前修订号（乐观校验）。 */
    public record EditRequest(
            @jakarta.validation.constraints.NotNull Integer revision,
            @JsonSerialize(using = ToStringSerializer.class) Long finalPriceCents,
            @JsonSerialize(using = ToStringSerializer.class) Long baseRentCents,
            @JsonSerialize(using = ToStringSerializer.class) Long depositCents,
            Integer rentDays,
            LocalDate startDate,
            @JsonSerialize(using = ToStringSerializer.class) Long meetingPlaceId,
            @jakarta.validation.constraints.Size(max = 40) String meetingPlaceText,
            @jakarta.validation.constraints.NotNull Instant meetingTime,
            @JsonSerialize(using = ToStringSerializer.class) Long returnMeetingPlaceId,
            @jakarta.validation.constraints.Size(max = 40) String returnMeetingPlaceText,
            Instant returnMeetingTime,
            String agreementNote) {
    }

    /** 确认约定：对当前修订号的确认；双方确认同一修订后锁定。 */
    public record AcceptRequest(
            @jakarta.validation.constraints.NotNull Integer revision) {
    }

    /** 约定条件（当前最新）。 */
    public record Terms(
            /** 标价参考（发起时商品公开价，不随商品编辑变化）。 */
            @JsonSerialize(using = ToStringSerializer.class) Long listPriceCents,
            /** 出售最终价。 */
            @JsonSerialize(using = ToStringSerializer.class) Long finalPriceCents,
            /** 租赁总租金。 */
            @JsonSerialize(using = ToStringSerializer.class) Long baseRentCents,
            @JsonSerialize(using = ToStringSerializer.class) Long depositCents,
            Integer rentDays,
            LocalDate startDate,
            LocalDate returnDueDate,
            @JsonSerialize(using = ToStringSerializer.class) Long meetingPlaceId,
            String meetingPlace,
            Instant meetingTime,
            @JsonSerialize(using = ToStringSerializer.class) Long returnMeetingPlaceId,
            String returnMeetingPlace,
            Instant returnMeetingTime,
            String agreementNote,
            /** 面交处理金额（出售=最终价；租赁=总租金+押金），线下处理。 */
            @JsonSerialize(using = ToStringSerializer.class) Long dueAtHandoverCents,
            @JsonSerialize(using = ToStringSerializer.class) Long dueAtReturnCents,
            /** 待确认截止时间（PENDING_RESPONSE 有效）。 */
            Instant responseDeadlineAt) {
    }

    /** 约定记录（卡片与列表）。 */
    public record Summary(
            @JsonSerialize(using = ToStringSerializer.class) String id,
            String orderNo,
            String orderType,
            String stage,
            Terms terms,
            /** 约定商品（求租沟通会话由发起时选择；ITEM 会话为会话商品）。 */
            @JsonSerialize(using = ToStringSerializer.class) Long itemId,
            String itemTitle,
            int agreementRevision,
            /** 发起方用户 ID 与角色（OWNER|BUYER）。 */
            @JsonSerialize(using = ToStringSerializer.class) Long initiatorId,
            String initiatedBy,
            boolean ownerConfirmed,
            boolean buyerConfirmed,
            /** 双方已确认同一修订（stage 非 PENDING_RESPONSE）。 */
            boolean locked,
            Instant createdAt,
            List<String> allowedActions) {
    }

    /** 商品会话的约定记录（标准分页）+ 当前待双方确认的约定。 */
    public record ListResponse(com.educycle.infrastructure.web.PageResponse<Summary> records,
                               Summary currentPending) {
    }
}
