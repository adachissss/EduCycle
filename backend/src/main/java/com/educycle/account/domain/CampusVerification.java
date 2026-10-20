package com.educycle.account.domain;

import com.educycle.infrastructure.common.AuthStatus;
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

import java.time.Instant;

/** 校园认证记录：每用户一条；驳回后重提更新原记录（02 §1）。 */
@Getter
@Setter
@Entity
@Table(name = "campus_verification")
public class CampusVerification {

    /** 记录状态 */
    public enum Status {
        PENDING, APPROVED, REJECTED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, unique = true)
    private Long userId;

    @Column(nullable = false, length = 64)
    private String school = "default";

    @Column(name = "full_name", nullable = false, length = 32)
    private String fullName;

    @Column(name = "student_no", nullable = false, length = 32)
    private String studentNo;

    /** 证明材料文件（本人上传的 verification_proof 文件） */
    @Column(name = "proof_file_id", nullable = false)
    private Long proofFileId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status = Status.PENDING;

    @Column(length = 255)
    private String reason;

    @Column(name = "submitted_at", nullable = false)
    private Instant submittedAt;

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;
}
