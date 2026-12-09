package com.educycle.trade.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.IdType;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** 物品占用（05 §4.1）：“是否存在有效占用”的权威来源，与 item.availability 同事务更新。 */
@Getter
@Setter
@TableName(value = "item_occupancy", autoResultMap = true)
public class ItemOccupancy {

    @TableId(value = "item_id", type = IdType.INPUT)
    private Long itemId;

    private Long orderId;

    private Instant occupiedAt = Instant.now();

    private Instant releasedAt;
}
