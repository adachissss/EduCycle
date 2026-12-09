package com.educycle.governance.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** 处罚（06 §1）：一条 sanction = 一个限制类型。 */
@Getter
@Setter
@TableName(value = "sanction", autoResultMap = true)
public class Sanction {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long caseId;

    private SanctionLevel level;

    /** 限制类型：PUBLISH_BAN / ITEM_TAKEDOWN / NEW_ORDER_BAN / ACCOUNT_SUSPENDED */
    private String sanctionType;

    private String reason;

    private Instant effectiveAt = Instant.now();

    /** 为空表示至人工撤销（L4 常见） */
    private Instant expiresAt;

    private SanctionStatus status = SanctionStatus.ACTIVE;

    private Long liftedBy;

    private Instant liftedAt;

    private Long createdBy;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;

    /** 是否生效（status=ACTIVE 且未过期）。 */
    public boolean isActive(Instant now) {
        return status == SanctionStatus.ACTIVE
                && (expiresAt == null || expiresAt.isAfter(now));
    }
}
