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

/** 案件（06 §1）：内容举报 / 履约纠纷。 */
@Getter
@Setter
@TableName(value = "case_record", autoResultMap = true)
public class CaseRecord {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private CaseKind kind;

    private Long reporterId;

    private Long targetUserId;

    private CaseRefType refType;

    private Long refId;

    private Long orderId;

    private ReasonType reasonType;

    private String description = "";

    private CaseStatus status = CaseStatus.OPEN;

    private String result;

    private Long resolvedBy;

    private Instant resolvedAt;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;
}
