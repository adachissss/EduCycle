package com.educycle.account.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** 一次性密码重置凭据（24 小时有效、单次使用，02 §1）。 */
@Getter
@Setter
@TableName(value = "account_recovery", autoResultMap = true)
public class AccountRecovery {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** 凭据的 SHA-256 十六进制（凭据本身仅签发响应可见一次） */
    private String credentialHash;

    private Instant expiresAt;

    private Instant usedAt;

    private Long createdBy;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;
}
