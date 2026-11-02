package com.educycle.trade.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/**
 * 交易订单（05 §1）：交易状态的唯一入口；PENDING_RESPONSE 为聊天中的交易约定（未锁定、不占用），
 * 双方确认同一修订后锁定并占用商品。owner_id 恒为商品物主、buyer_id 恒为会话另一方，
 * initiator_id 记录约定由谁发起。snapshot.agreement 为约定成交依据，不被商品编辑覆盖。
 * stage 与 dispute_flag 分开存储。
 */
@Getter
@Setter
@Entity
@Table(name = "trade_order")
public class TradeOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_no", nullable = false, length = 32)
    private String orderNo;

    @Column(name = "buyer_id", nullable = false)
    private Long buyerId;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    /** 约定发起方：物主或买方（发起资格为商品会话参与者）。 */
    @Column(name = "initiator_id", nullable = false)
    private Long initiatorId;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    /** 来源求租需求（08 落地后回填；不加外键，服务层校验） */
    @Column(name = "source_demand_id")
    private Long sourceDemandId;

    /** 来源商品会话（租赁约定从商品会话发起；不加外键，服务层校验） */
    @Column(name = "source_conversation_id")
    private Long sourceConversationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "order_type", nullable = false, length = 8)
    private OrderType orderType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStage stage = OrderStage.PENDING_RESPONSE;

    /** 存在未决争议（款项异议/履约案件）时暂停自动完成 */
    @Column(name = "dispute_flag", nullable = false)
    private Boolean disputeFlag = false;

    /** 单价（分）：出售为售价；租赁为空，租金以约定总额 base_rent_cents 为准 */
    @Column(name = "unit_price_cents")
    private Long unitPriceCents;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "rent_days")
    private Integer rentDays;

    @Column(name = "base_rent_cents")
    private Long baseRentCents;

    @Column(name = "deposit_cents", nullable = false)
    private Long depositCents = 0L;

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "return_due_date")
    private LocalDate returnDueDate;

    @Column(name = "meeting_place_id")
    private Long meetingPlaceId;

    /** 学生自行填写的面交地点；与 meetingPlaceId 二选一。 */
    @Column(name = "meeting_place_text", length = 40)
    private String meetingPlaceText;

    @Column(name = "meeting_time")
    private Instant meetingTime;

    @Column(name = "return_meeting_place_id")
    private Long returnMeetingPlaceId;

    /** 学生自行填写的归还地点；与 returnMeetingPlaceId 二选一。 */
    @Column(name = "return_meeting_place_text", length = 40)
    private String returnMeetingPlaceText;

    @Column(name = "return_meeting_time")
    private Instant returnMeetingTime;

    /** 双方确认的归还变更；为空时使用约定快照的归还时间/地点。 */
    @Column(name = "effective_return_at")
    private Instant effectiveReturnAt;

    @Column(name = "effective_return_place_id")
    private Long effectiveReturnPlaceId;

    /** 归还变更确认后的自定义归还地点；与 effectiveReturnPlaceId 二选一。 */
    @Column(name = "effective_return_place_text", length = 40)
    private String effectiveReturnPlaceText;

    /** 下单快照（05 §1）：商品 + 价格 + 须知，不被后续编辑覆盖 */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> snapshot = new HashMap<>();

    /** 客户端幂等键：(initiator_id, idempotency_key) 唯一（约定由发起方发起） */
    @Column(name = "idempotency_key", nullable = false, length = 64)
    private String idempotencyKey;

    @Column(name = "response_deadline_at", nullable = false)
    private Instant responseDeadlineAt;

    /** 约定修订号：内容实际修改时 +1，双方确认随之清空。 */
    @Column(name = "agreement_revision", nullable = false)
    private Integer agreementRevision = 0;

    /** 卖家（物主）确认当前修订的时间。 */
    @Column(name = "owner_confirmed_at")
    private Instant ownerConfirmedAt;

    /** 买家确认当前修订的时间；双方确认同一修订后锁定。 */
    @Column(name = "buyer_confirmed_at")
    private Instant buyerConfirmedAt;

    @Column(name = "accepted_at")
    private Instant acceptedAt;

    @Column(name = "handover_at")
    private Instant handoverAt;

    @Column(name = "returned_at")
    private Instant returnedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancel_reason", length = 255)
    private String cancelReason;

    @Column(name = "cancelled_by")
    private Long cancelledBy;

    @Column(name = "abnormal_closed_at")
    private Instant abnormalClosedAt;

    @Column(name = "abnormal_reason", columnDefinition = "text")
    private String abnormalReason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "abnormal_details", columnDefinition = "jsonb")
    private Map<String, Object> abnormalDetails;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public boolean isParticipant(long userId) {
        return buyerId == userId || ownerId == userId;
    }

    /** 发起方角色：OWNER（物主）/ BUYER（买方）。 */
    public String initiatedBy() {
        return ownerId.equals(initiatorId) ? "OWNER" : "BUYER";
    }
}
