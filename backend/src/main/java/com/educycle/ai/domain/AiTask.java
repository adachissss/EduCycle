package com.educycle.ai.domain;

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
import java.util.HashMap;
import java.util.Map;

/**
 * AI 任务（10 §1）：流程类型、最小输入摘要（不含身份证明与完整聊天）、
 * 提示词配置标识、模型标识、结构化输出、状态与耗时。
 */
@Getter
@Setter
@TableName(value = "ai_task", autoResultMap = true)
public class AiTask {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private AiFlowType flowType;

    private Long initiatorId;

    private AiRefType refType;

    private Long refId;

    @TableField(typeHandler = JsonColumn.ObjectMap.class)
    private Map<String, Object> inputSummary = new HashMap<>();

    private String promptConfigKey;

    private String modelId;

    @TableField(typeHandler = JsonColumn.ObjectMap.class)
    private Map<String, Object> output;

    private AiTaskStatus status = AiTaskStatus.PENDING;

    /** 稳定业务错误码（ErrorCode 名），不存供应商响应体（10 §2.5）。 */
    private String errorMessage;

    private Integer durationMs;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;

    private Instant finishedAt;
}
