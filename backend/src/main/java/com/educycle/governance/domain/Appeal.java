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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** 申诉（06 §1）：每笔处罚一次。 */
@Getter
@Setter
@Entity
@Table(name = "appeal")
public class Appeal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sanction_id", nullable = false)
    private Long sanctionId;

    @Column(name = "appellant_id", nullable = false)
    private Long appellantId;

    @Column(nullable = false, length = 2048)
    private String content;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "evidence_file_ids", nullable = false, columnDefinition = "jsonb")
    private List<Long> evidenceFileIds = new ArrayList<>();

    @CreationTimestamp
    @Column(name = "submitted_at", nullable = false, updatable = false)
    private Instant submittedAt;

    /** 复核目标（submitted_at + 48h，仅展示与提醒） */
    @Column(name = "review_due_at", nullable = false)
    private Instant reviewDueAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 8)
    private AppealStatus status = AppealStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(length = 12)
    private AppealResult result;

    @Column(name = "review_note", length = 1024)
    private String reviewNote;

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;
}
