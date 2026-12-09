package com.educycle.demand.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * 求租反向联系（08 §4）：物主在求租墙主动联系求租者，选择一个自己在租商品建立商品会话。
 * 唯一约束 (demand_id, owner_id)：一个物主对一条需求只有一个会话，只承载一笔成交。
 */
@Getter
@Setter
@TableName(value = "demand_contact", autoResultMap = true)
public class DemandContact {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long demandId;

    private Long ownerId;

    private Long itemId;

    private Long conversationId;

    private DemandContactStatus status = DemandContactStatus.OPEN;

    /** 成交后的订单（仅 ORDERED 回填）。 */
    private Long orderId;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;
}
