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
import java.util.HashMap;
import java.util.Map;

/**
 * 预约变更（05 §3.4）：双方确认制；proposal 按 change_type 解析：
 * CANCEL {reason} / RESCHEDULE {meetingPlaceId, meetingTime} /
 * RETURN_SCHEDULE {returnDate, returnMeetingPlaceId, returnMeetingTime, note?} /
 * AMOUNT_ADJUST {fundType, amountCents, payerId, payeeId, settlement, note, againstFundId?}
 */
@Getter
@Setter
@TableName(value = "order_change", autoResultMap = true)
public class OrderChange {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long orderId;

    private ChangeType changeType;

    @TableField(typeHandler = JsonColumn.ObjectMap.class)
    private Map<String, Object> proposal = new HashMap<>();

    private Long proposedBy;

    private ChangeStatus status = ChangeStatus.PENDING;

    private String responseNote;

    private Long respondedBy;

    private Instant respondedAt;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;
}
