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
import org.hibernate.type.SqlTypes;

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
@Entity
@Table(name = "order_change")
public class OrderChange {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "change_type", nullable = false, length = 20)
    private ChangeType changeType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> proposal = new HashMap<>();

    @Column(name = "proposed_by", nullable = false)
    private Long proposedBy;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private ChangeStatus status = ChangeStatus.PENDING;

    @Column(name = "response_note", length = 255)
    private String responseNote;

    @Column(name = "responded_by")
    private Long respondedBy;

    @Column(name = "responded_at")
    private Instant respondedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
