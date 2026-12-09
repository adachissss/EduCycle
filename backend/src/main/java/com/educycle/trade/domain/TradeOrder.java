package com.educycle.trade.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.educycle.infrastructure.persistence.JsonColumn;
import lombok.Getter;
import lombok.Setter;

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
@TableName(value = "trade_order", autoResultMap = true)
public class TradeOrder {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String orderNo;

    private Long buyerId;

    private Long ownerId;

    /** 约定发起方：物主或买方（发起资格为商品会话参与者）。 */
    private Long initiatorId;

    private Long itemId;

    /** 来源求租需求（08 落地后回填；不加外键，服务层校验） */
    private Long sourceDemandId;

    /** 来源商品会话（租赁约定从商品会话发起；不加外键，服务层校验） */
    private Long sourceConversationId;

    private OrderType orderType;

    private OrderStage stage = OrderStage.PENDING_RESPONSE;

    /** 存在未决争议（款项异议/履约案件）时暂停自动完成 */
    private Boolean disputeFlag = false;

    /** 单价（分）：出售为售价；租赁为空，租金以约定总额 base_rent_cents 为准 */
    private Long unitPriceCents;

    private Integer rentDays;

    private Long baseRentCents;

    private Long depositCents = 0L;

    private LocalDate startDate;

    private LocalDate returnDueDate;

    private Long meetingPlaceId;

    /** 学生自行填写的面交地点；与 meetingPlaceId 二选一。 */
    private String meetingPlaceText;

    private Instant meetingTime;

    private Long returnMeetingPlaceId;

    /** 学生自行填写的归还地点；与 returnMeetingPlaceId 二选一。 */
    private String returnMeetingPlaceText;

    private Instant returnMeetingTime;

    /** 双方确认的归还变更；为空时使用约定快照的归还时间/地点。 */
    private Instant effectiveReturnAt;

    private Long effectiveReturnPlaceId;

    /** 归还变更确认后的自定义归还地点；与 effectiveReturnPlaceId 二选一。 */
    private String effectiveReturnPlaceText;

    /** 下单快照（05 §1）：商品 + 价格 + 须知，不被后续编辑覆盖 */
    @TableField(typeHandler = JsonColumn.ObjectMap.class)
    private Map<String, Object> snapshot = new HashMap<>();

    /** 客户端幂等键：(initiator_id, idempotency_key) 唯一（约定由发起方发起） */
    private String idempotencyKey;

    private Instant responseDeadlineAt;

    /** 约定修订号：内容实际修改时 +1，双方确认随之清空。 */
    private Integer agreementRevision = 0;

    /** 卖家（物主）确认当前修订的时间。 */
    private Instant ownerConfirmedAt;

    /** 买家确认当前修订的时间；双方确认同一修订后锁定。 */
    private Instant buyerConfirmedAt;

    private Instant acceptedAt;

    private Instant handoverAt;

    private Instant returnedAt;

    private Instant completedAt;

    private Instant cancelledAt;

    private String cancelReason;

    private Long cancelledBy;

    private Instant abnormalClosedAt;

    private String abnormalReason;

    @TableField(typeHandler = JsonColumn.ObjectMap.class)
    private Map<String, Object> abnormalDetails;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;

    public boolean isParticipant(long userId) {
        return buyerId == userId || ownerId == userId;
    }

    /** 发起方角色：OWNER（物主）/ BUYER（买方）。 */
    public String initiatedBy() {
        return ownerId.equals(initiatorId) ? "OWNER" : "BUYER";
    }
}
