package com.educycle.trade.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** 交接确认行（05 §3.5）：绑定所属修订，任何情况下不删除；对方确认后冻结。 */
@Getter
@Setter
@Entity
@Table(name = "handover_confirmation")
public class HandoverConfirmation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "handover_id", nullable = false)
    private Long handoverId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "confirmed_at", nullable = false)
    private Instant confirmedAt = Instant.now();
}
