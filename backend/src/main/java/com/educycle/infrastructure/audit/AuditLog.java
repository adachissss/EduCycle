package com.educycle.infrastructure.audit;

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
import java.util.Map;

/** 审计日志（01 §1）。 */
@Getter
@Setter
@TableName(value = "audit_log", autoResultMap = true)
public class AuditLog {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long actorId;

    private String action;

    private String targetType;

    private Long targetId;

    private String reason;

    @TableField(typeHandler = JsonColumn.ObjectMap.class)
    private Map<String, Object> details;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;
}
