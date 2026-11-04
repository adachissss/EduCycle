package com.educycle.support.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;

@Getter @Setter @Entity @Table(name = "support_ticket")
public class SupportTicket {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long userId;
    @Column(nullable = false, length = 64) private String clientRequestId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16) private TicketCategory category;
    @Column(nullable = false, length = 80) private String title;
    @Column(length = 200) private String pagePath;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16) private TicketStatus status = TicketStatus.OPEN;
    @Column(nullable = false) private int version;
    @Column(nullable = false) private int messageCount;
    @Column(nullable = false, updatable = false) private Instant createdAt = Instant.now();
    @Column(nullable = false) private Instant updatedAt = Instant.now();
}
