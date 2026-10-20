package com.educycle.infrastructure.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;

/** 审计记录入口（01 §3）。 */
@Service
public class AuditService {

    private final AuditLogRepository repository;

    public AuditService(AuditLogRepository repository) {
        this.repository = repository;
    }

    /** 审计查询（01 §2.2 GET /admin/audit-logs）。 */
    @Transactional(readOnly = true)
    public Page<AuditLogRepository.AuditLogView> searchPage(Long actorId, String action, Instant from,
                                                            Instant to, Pageable pageable) {
        return repository.searchPage(actorId, action, from, to, pageable);
    }

    @Transactional
    public void record(Long actorId, String action, String targetType, Long targetId, String reason,
                       Map<String, Object> details) {
        AuditLog log = new AuditLog();
        log.setActorId(actorId);
        log.setAction(action);
        log.setTargetType(targetType);
        log.setTargetId(targetId);
        log.setReason(reason);
        log.setDetails(details);
        repository.save(log);
    }

    public void record(Long actorId, String action, String targetType, Long targetId) {
        record(actorId, action, targetType, targetId, null, null);
    }
}
