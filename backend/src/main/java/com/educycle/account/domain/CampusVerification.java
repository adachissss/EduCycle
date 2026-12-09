package com.educycle.account.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.IdType;
import com.educycle.infrastructure.common.AuthStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** 校园认证记录：每用户一条；驳回后重提更新原记录（02 §1）。 */
@Getter
@Setter
@TableName(value = "campus_verification", autoResultMap = true)
public class CampusVerification {

    /** 记录状态 */
    public enum Status {
        PENDING, APPROVED, REJECTED
    }

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String school = "default";

    private String fullName;

    private String studentNo;

    /** 证明材料文件（本人上传的 verification_proof 文件） */
    private Long proofFileId;

    private Status status = Status.PENDING;

    private String reason;

    private Instant submittedAt;

    private Long reviewedBy;

    private Instant reviewedAt;
}
