package com.educycle.ai.domain;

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
import java.util.HashMap;
import java.util.Map;

/**
 * AI 任务（10 §1）：流程类型、最小输入摘要（不含身份证明与完整聊天）、
 * 提示词配置标识、模型标识、结构化输出、状态与耗时。
 */
@Getter
@Setter
@Entity
@Table(name = "ai_task")
public class AiTask {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "flow_type", nullable = false, length = 20)
    private AiFlowType flowType;

    @Column(name = "initiator_id", nullable = false)
    private Long initiatorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "ref_type", length = 16)
    private AiRefType refType;

    @Column(name = "ref_id")
    private Long refId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "input_summary", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> inputSummary = new HashMap<>();

    @Column(name = "prompt_config_key", nullable = false, length = 64)
    private String promptConfigKey;

    @Column(name = "model_id", nullable = false, length = 64)
    private String modelId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> output;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private AiTaskStatus status = AiTaskStatus.PENDING;

    /** 稳定业务错误码（ErrorCode 名），不存供应商响应体（10 §2.5）。 */
    @Column(name = "error_message", columnDefinition = "text")
    private String errorMessage;

    @Column(name = "duration_ms")
    private Integer durationMs;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "finished_at")
    private Instant finishedAt;
}
