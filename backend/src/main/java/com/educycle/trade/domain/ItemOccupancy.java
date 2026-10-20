package com.educycle.trade.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** 物品占用（05 §4.1）：“是否存在有效占用”的权威来源，与 item.availability 同事务更新。 */
@Getter
@Setter
@Entity
@Table(name = "item_occupancy")
public class ItemOccupancy {

    @Id
    @Column(name = "item_id")
    private Long itemId;

    @Column(name = "order_id", nullable = false, unique = true)
    private Long orderId;

    @Column(name = "occupied_at", nullable = false)
    private Instant occupiedAt = Instant.now();

    @Column(name = "released_at")
    private Instant releasedAt;
}
