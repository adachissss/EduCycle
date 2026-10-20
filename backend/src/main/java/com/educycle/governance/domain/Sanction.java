package com.educycle.governance.domain;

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

/** 处罚（06 §1）：一条 sanction = 一个限制类型。 */
@Getter
@Setter
@Entity
@Table(name = "sanction")
public class Sanction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "case_id")
    private Long caseId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 4)
    private SanctionLevel level;

    /** 限制类型：PUBLISH_BAN / ITEM_TAKEDOWN / NEW_ORDER_BAN / ACCOUNT_SUSPENDED */
    @Column(name = "sanction_type", nullable = false, length = 24)
    private String sanctionType;

    @Column(nullable = false, length = 1024)
    private String reason;

    @Column(name = "effective_at", nullable = false)
    private Instant effectiveAt = Instant.now();

    /** 为空表示至人工撤销（L4 常见） */
    @Column(name = "expires_at")
    private Instant expiresAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 8)
    private SanctionStatus status = SanctionStatus.ACTIVE;

    @Column(name = "lifted_by")
    private Long liftedBy;

    @Column(name = "lifted_at")
    private Instant liftedAt;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** 是否生效（status=ACTIVE 且未过期）。 */
    public boolean isActive(Instant now) {
        return status == SanctionStatus.ACTIVE
                && (expiresAt == null || expiresAt.isAfter(now));
    }
}
