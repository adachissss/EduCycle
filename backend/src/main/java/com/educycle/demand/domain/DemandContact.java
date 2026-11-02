package com.educycle.demand.domain;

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

import java.time.Instant;

/**
 * 求租反向联系（08 §4）：物主在求租墙主动联系求租者，选择一个自己在租商品建立商品会话。
 * 唯一约束 (demand_id, owner_id)：一个物主对一条需求只有一个会话，只承载一笔成交。
 */
@Getter
@Setter
@Entity
@Table(name = "demand_contact")
public class DemandContact {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "demand_id", nullable = false)
    private Long demandId;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    @Column(name = "conversation_id", nullable = false)
    private Long conversationId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private DemandContactStatus status = DemandContactStatus.OPEN;

    /** 成交后的订单（仅 ORDERED 回填）。 */
    @Column(name = "order_id")
    private Long orderId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
