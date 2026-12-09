package com.educycle.trade.domain;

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
import java.util.Map;

/**
 * 交接单（05 §3.5）：每 (order, kind, revision) 唯一；确认事实（handover_confirmation）永不删除。
 * checklist: [{label, result: OK|BAD|NA, note?}]；照片/视频经 file_attachment（handover_photo / handover_video）。
 */
@Getter
@Setter
@TableName(value = "handover_record", autoResultMap = true)
public class HandoverRecord {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long orderId;

    private HandoverKind kind;

    private Integer revision = 1;

    private Long submittedBy;

    @TableField(typeHandler = JsonColumn.Objects.class)
    private List<Map<String, Object>> checklist = new ArrayList<>();

    private String flaws = "";

    @TableField(typeHandler = JsonColumn.Strings.class)
    private List<String> accessories = new ArrayList<>();

    private String note = "";

    /** RETURN 交接的物主必填：商品归还后状态（AVAILABLE 重新上架 / OFF_SHELF 待处理） */
    private String itemState;

    /** 线下款项处理声明：{offlineSettled, depositRefundCents, depositDeductionCents, deductionReason} */
    @TableField(typeHandler = JsonColumn.ObjectMap.class)
    private Map<String, Object> settlementSummary;

    private HandoverStatus status = HandoverStatus.SUBMITTED;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;
}
