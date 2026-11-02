package com.educycle.messaging.domain;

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
 * 会话（04 §1）：固定两人，participant1_id &lt; participant2_id 保证唯一表示。
 * ITEM 会话按“商品 + 两人”去重；ORDER 会话按订单唯一（05 建单时同事务创建）。
 * 不通过发送聊天改变订单状态（订单动作走 05）。
 */
@Getter
@Setter
@Entity
@Table(name = "conversation")
public class Conversation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 8)
    private Kind kind;

    /** ITEM 会话：关联商品（05 前无 ORDER 会话，itemId 可空） */
    @Column(name = "item_id")
    private Long itemId;

    /** ORDER 会话：关联订单（trade_order 在 V3 创建，不加外键，服务层校验） */
    @Column(name = "order_id")
    private Long orderId;

    /** 来源求租需求（物主主动联系求租者建立会话时写入；需求结束后仍可聊天）。 */
    @Column(name = "source_demand_id")
    private Long sourceDemandId;

    @Column(name = "participant1_id", nullable = false)
    private Long participant1Id;

    @Column(name = "participant2_id", nullable = false)
    private Long participant2Id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 8)
    private Status status = Status.ACTIVE;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public boolean isParticipant(long userId) {
        return participant1Id.equals(userId) || participant2Id.equals(userId);
    }

    public long otherParticipant(long userId) {
        return participant1Id.equals(userId) ? participant2Id : participant1Id;
    }

    public enum Kind {
        ITEM,
        ORDER,
        /** 求租沟通：来源需求固定、无商品；选定商品后转到 ITEM 会话谈交易。 */
        DEMAND
    }

    public enum Status {
        ACTIVE,
        CLOSED
    }
}
