package com.educycle.ledger.domain;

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
 * 平台服务收支台账（07 §1）：只记录“谁、以什么身份、多少金额、谁确认”；
 * 不对接支付、不持有余额；押金与物主收入（货款/租金）不进入本表。
 */
@Getter
@Setter
@Entity
@Table(name = "service_ledger")
public class ServiceLedger {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 服务项目名称（INCOME 取款项说明；EXPENSE 为录入名称，1–64） */
    @Column(name = "item_name", nullable = false, length = 64)
    private String itemName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 8)
    private LedgerDirection direction;

    @Column(name = "amount_cents", nullable = false)
    private Long amountCents;

    @Column(name = "order_id")
    private Long orderId;

    /** 来源款项；同一业务来源唯一入账（uk_ledger_fund） */
    @Column(name = "fund_id")
    private Long fundId;

    @Column(name = "provider_id", nullable = false)
    private Long providerId;

    @Column(name = "payee_id", nullable = false)
    private Long payeeId;

    /** 确认人：INCOME 为收款确认的平台账号；EXPENSE 为录入的后台账号 */
    @Column(name = "confirmed_by", nullable = false)
    private Long confirmedBy;

    @Column(name = "evidence_file_id")
    private Long evidenceFileId;

    @Column(nullable = false, columnDefinition = "text")
    private String note = "";

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
