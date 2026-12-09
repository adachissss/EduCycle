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

/** refresh token：库中只存 SHA-256 哈希（02 §1）。 */
@Getter
@Setter
@TableName(value = "refresh_token", autoResultMap = true)
public class RefreshToken {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** SHA-256 十六进制（64 字符） */
    private String tokenHash;

    private Instant expiresAt;

    /** 首次轮换时间；多标签页宽限从此时起算，重复刷新不延长。 */
    private Instant rotatedAt;

    /** 强制撤销时间；退出、改密、停用与重用检测均立即失效。 */
    private Instant revokedAt;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;
}
