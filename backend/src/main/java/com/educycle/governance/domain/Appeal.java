package com.educycle.governance.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.educycle.infrastructure.persistence.JsonColumn;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** 申诉（06 §1）：每笔处罚一次。 */
@Getter
@Setter
@TableName(value = "appeal", autoResultMap = true)
public class Appeal {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long sanctionId;

    private Long appellantId;

    private String content;

    @TableField(typeHandler = JsonColumn.Longs.class)
    private List<Long> evidenceFileIds = new ArrayList<>();

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant submittedAt;

    /** 复核目标（submitted_at + 48h，仅展示与提醒） */
    private Instant reviewDueAt;

    private AppealStatus status = AppealStatus.PENDING;

    private AppealResult result;

    private String reviewNote;

    private Long reviewedBy;

    private Instant reviewedAt;
}
