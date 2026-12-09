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
import java.util.HashMap;
import java.util.Map;

/** 订单事件（05 §4.3）：追加写入，不修改；时间线接口直接读本表。 */
@Getter
@Setter
@TableName(value = "order_event", autoResultMap = true)
public class OrderEvent {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long orderId;

    private String eventType;

    private String fromStage;

    private String toStage;

    private Long actorId;

    private String reason;

    @TableField(typeHandler = JsonColumn.ObjectMap.class)
    private Map<String, Object> details = new HashMap<>();

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;
}
