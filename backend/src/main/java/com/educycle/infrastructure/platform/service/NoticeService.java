package com.educycle.infrastructure.platform.service;

import com.educycle.infrastructure.platform.domain.Notice;
import com.educycle.infrastructure.platform.repository.NoticeRepository;

import com.educycle.infrastructure.audit.AuditActions;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.platform.dto.NoticeDto;
import com.educycle.infrastructure.platform.dto.NoticeRequest;
import com.educycle.infrastructure.web.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 交易与租赁须知版本管理（01 §2.2）。 */
@Service
public class NoticeService {

    private final NoticeRepository repository;
    private final AuditService auditService;

    public NoticeService(NoticeRepository repository, AuditService auditService) {
        this.repository = repository;
        this.auditService = auditService;
    }

    /** 管理端：版本列表。 */
    @Transactional(readOnly = true)
    public List<NoticeDto> list() {
        return repository.findAllByOrderByPublishedAtDesc().stream().map(NoticeDto::from).toList();
    }

    /** 管理端：发布新版本；同事务把旧版 is_current 置 false（01 §2.2）。 */
    @Transactional
    public NoticeDto publish(NoticeRequest request, CurrentUser admin) {
        repository.clearCurrent();
        Notice notice = new Notice();
        notice.setTitle(request.title().trim());
        notice.setContent(request.content());
        notice.setIsCurrent(true);
        notice.setPublishedBy(admin.id());
        Notice saved = repository.save(notice);
        auditService.record(admin.id(), AuditActions.NOTICE_PUBLISH, "notice", saved.getId());
        return NoticeDto.from(saved);
    }

    /** 当前版本（订单创建时写入快照，05 使用）。 */
    @Transactional(readOnly = true)
    public NoticeDto current() {
        return repository.findFirstByIsCurrentTrue()
                .map(NoticeDto::from)
                .orElseThrow(() -> new BizException(ErrorCode.INTERNAL_ERROR, "当前版本须知缺失"));
    }
}
