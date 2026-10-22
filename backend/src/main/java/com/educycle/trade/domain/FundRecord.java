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

import java.time.Instant;

/**
 * 款项（05 §3.6）：平台不托管资金，“已结清”= 付款方 DECLARED + 收款方 CONFIRMED + 无争议。
 * 核心款项（货款/租金/押金/约定服务费）由系统按快照创建，金额不可改，调整一律新增款项。
 */
@Getter
@Setter
@Entity
@Table(name = "fund_record")
public class FundRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "fund_type", nullable = false, length = 16)
    private FundType fundType;

    @Column(name = "payer_id", nullable = false)
    private Long payerId;

    @Column(name = "payee_id", nullable = false)
    private Long payeeId;

    @Column(name = "amount_cents", nullable = false)
    private Long amountCents;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private SettlementMethod settlement = SettlementMethod.OFFLINE;

    @Enumerated(EnumType.STRING)
    @Column(name = "due_context", nullable = false, length = 16)
    private DueContext dueContext = DueContext.AT_HANDOVER;

    /** 押金抵扣指向的押金款项（DEPOSIT_OFFSET） */
    @Column(name = "against_fund_id")
    private Long againstFundId;

    /** 由预约变更生成的款项（不可撤回，05 §3.4/§3.6）。 */
    @Column(name = "source_change_id")
    private Long sourceChangeId;

    @Column(nullable = false, columnDefinition = "text")
    private String note = "";

    @Column(nullable = false)
    private Boolean disputed = false;

    /** 直接创建者（协商款项可撤回的前提） */
    @Column(name = "created_by")
    private Long createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
