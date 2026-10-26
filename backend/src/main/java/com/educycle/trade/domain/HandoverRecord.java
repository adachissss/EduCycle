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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 交接单（05 §3.5）：每 (order, kind, revision) 唯一；确认事实（handover_confirmation）永不删除。
 * checklist: [{label, result: OK|BAD|NA, note?}]；照片/视频经 file_attachment（handover_photo / handover_video）。
 */
@Getter
@Setter
@Entity
@Table(name = "handover_record")
public class HandoverRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private HandoverKind kind;

    @Column(nullable = false)
    private Integer revision = 1;

    @Column(name = "submitted_by", nullable = false)
    private Long submittedBy;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private List<Map<String, Object>> checklist = new ArrayList<>();

    @Column(nullable = false, columnDefinition = "text")
    private String flaws = "";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private List<String> accessories = new ArrayList<>();

    @Column(nullable = false, columnDefinition = "text")
    private String note = "";

    /** RETURN 交接的物主必填：商品归还后状态（AVAILABLE 重新上架 / OFF_SHELF 待处理） */
    @Column(name = "item_state", length = 12)
    private String itemState;

    /** 线下款项处理声明：{offlineSettled, depositRefundCents, depositDeductionCents, deductionReason} */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "settlement_summary", columnDefinition = "jsonb")
    private Map<String, Object> settlementSummary;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private HandoverStatus status = HandoverStatus.SUBMITTED;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
