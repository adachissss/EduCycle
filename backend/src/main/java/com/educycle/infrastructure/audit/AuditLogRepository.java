package com.educycle.infrastructure.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    interface AuditLogView {
        Long getId();

        String getAction();

        String getTargetType();

        Long getTargetId();

        String getReason();

        Instant getCreatedAt();

        Long getActorId();

        String getActorNickname();
    }

    @Query(value = "select a.id as id, a.action as action, a.target_type as targetType, " +
            "a.target_id as targetId, a.reason as reason, a.created_at as createdAt, " +
            "a.actor_id as actorId, u.nickname as actorNickname " +
            "from audit_log a join app_user u on u.id = a.actor_id " +
            "where (cast(:actorId as bigint) is null or a.actor_id = :actorId) " +
            "and (cast(:action as varchar) is null or a.action = :action) " +
            "and (cast(:from as timestamptz) is null or a.created_at >= :from) " +
            "and (cast(:to as timestamptz) is null or a.created_at <= :to) " +
            "order by a.created_at desc, a.id desc",
            countQuery = "select count(*) from audit_log a " +
            "where (cast(:actorId as bigint) is null or a.actor_id = :actorId) " +
            "and (cast(:action as varchar) is null or a.action = :action) " +
            "and (cast(:from as timestamptz) is null or a.created_at >= :from) " +
            "and (cast(:to as timestamptz) is null or a.created_at <= :to)",
            nativeQuery = true)
    Page<AuditLogView> searchPage(@Param("actorId") Long actorId, @Param("action") String action,
                                  @Param("from") Instant from, @Param("to") Instant to,
                                  Pageable pageable);
}
