package com.educycle.infrastructure.platform.controller;

import com.educycle.infrastructure.audit.AuditLogRepository.AuditLogView;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.infrastructure.platform.dto.AuditLogDto;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

import static com.educycle.infrastructure.persistence.DatabaseTime.fromUtc;

/** 审计日志查询（01 §2.2，REVIEWER 或 ADMIN）。 */
@RestController
@RequestMapping("/api/v1/admin/audit-logs")
public class AdminAuditLogController {

    private final AuditService auditService;

    public AdminAuditLogController(AuditService auditService) {
        this.auditService = auditService;
    }

    @GetMapping
    public PageResponse<AuditLogDto> search(
            @RequestParam(required = false) Long actorId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @Valid PageQuery page) {
        Page<AuditLogView> result = auditService.searchPage(actorId, action, from, to, page.toPageable());
        return result.map(v -> new AuditLogDto(v.getId(),
                new AuditLogDto.ActorDto(v.getActorId(), v.getActorNickname()),
                v.getAction(), v.getTargetType(), v.getTargetId(), v.getReason(), fromUtc(v.getCreatedAt())))
                .getContent().stream()
                .collect(java.util.stream.Collectors.collectingAndThen(
                        java.util.stream.Collectors.toList(),
                        items -> PageResponse.of(items, page.getPage(), page.getSize(),
                                result.getTotalElements())));
    }
}
