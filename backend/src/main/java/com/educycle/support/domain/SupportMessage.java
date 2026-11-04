package com.educycle.support.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Getter @Setter @Entity @Table(name = "support_message")
public class SupportMessage {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long ticketId;
    @Column(nullable = false) private Long authorId;
    @Column(nullable = false) private boolean adminReply;
    @Column(nullable = false, columnDefinition = "text") private String content;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable = false, columnDefinition = "jsonb")
    private List<Long> fileIds = new ArrayList<>();
    @Enumerated(EnumType.STRING) @Column(length = 16) private TicketStatus status;
    @Column(nullable = false, updatable = false) private Instant createdAt = Instant.now();
}
