package com.educycle.messaging.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/**
 * 站内通知（04 §1）：按“用户 + 事件实例”（event_key）唯一去重，
 * 同一事件实例重复扫描不重复通知；同一事件类型不同发生时刻可多次通知。
 */
@Getter
@Setter
@Entity
@Table(name = "notification")
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "event_type", nullable = false, length = 32)
    private String eventType;

    @Column(name = "event_key", nullable = false, length = 64)
    private String eventKey;

    /** ORDER/ITEM/FUND/CASE/SANCTION/VERIFICATION/DEMAND，可空 */
    @Column(name = "ref_type", length = 16)
    private String refType;

    @Column(name = "ref_id")
    private Long refId;

    @Column(nullable = false, length = 128)
    private String title;

    @Column(nullable = false, columnDefinition = "text")
    private String body = "";

    @Column(name = "read_at")
    private Instant readAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
