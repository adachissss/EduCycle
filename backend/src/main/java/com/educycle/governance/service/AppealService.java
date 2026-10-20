package com.educycle.governance.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.governance.domain.Appeal;
import com.educycle.governance.domain.AppealResult;
import com.educycle.governance.domain.AppealStatus;
import com.educycle.governance.domain.Sanction;
import com.educycle.governance.domain.SanctionLevel;
import com.educycle.governance.domain.SanctionStatus;
import com.educycle.governance.dto.AppealDto;
import com.educycle.governance.repository.AppealRepository;
import com.educycle.governance.repository.SanctionRepository;
import com.educycle.infrastructure.audit.AuditActions;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.infrastructure.common.NotificationEvent;
import com.educycle.infrastructure.common.Role;
import com.educycle.infrastructure.common.UserNotifier;
import com.educycle.infrastructure.config.EduCycleProperties;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.file.FileObject;
import com.educycle.infrastructure.file.FileObjectRepository;
import com.educycle.infrastructure.file.FilePurpose;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 申诉（06 §2.1/§2.2）：72h 窗口内每笔处罚一次；复核维持/减轻/撤销。
 */
@Service
public class AppealService {

    private final AppealRepository appealRepository;
    private final SanctionRepository sanctionRepository;
    private final AppUserRepository appUserRepository;
    private final FileObjectRepository fileRepository;
    private final UserCapabilityService capabilityService;
    private final EduCycleProperties props;
    private final UserNotifier notifier;
    private final AuditService auditService;

    public AppealService(AppealRepository appealRepository,
                         SanctionRepository sanctionRepository,
                         AppUserRepository appUserRepository,
                         FileObjectRepository fileRepository,
                         UserCapabilityService capabilityService,
                         EduCycleProperties props,
                         UserNotifier notifier,
                         AuditService auditService) {
        this.appealRepository = appealRepository;
        this.sanctionRepository = sanctionRepository;
        this.appUserRepository = appUserRepository;
        this.fileRepository = fileRepository;
        this.capabilityService = capabilityService;
        this.props = props;
        this.notifier = notifier;
        this.auditService = auditService;
    }

    // ---------- 学生端 ----------

    /** 申诉：仅被处罚本人；每笔一次；effective_at + appeal-window 内。 */
    @Transactional
    public AppealDto.SubmitResponse submit(long me, long sanctionId, AppealDto.SubmitRequest req) {
        Sanction s = sanctionRepository.findById(sanctionId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "处罚不存在"));
        if (!s.getUserId().equals(me)) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅被处罚本人可申诉");
        }
        AppUser user = appUserRepository.findById(me)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
        capabilityService.requireCanPerform(user);
        if (appealRepository.findBySanctionId(sanctionId).isPresent()) {
            throw new BizException(ErrorCode.CONFLICT, "该处罚已申诉过");
        }
        Instant deadline = s.getEffectiveAt().plus(props.getTrade().getAppealWindow());
        if (Instant.now().isAfter(deadline)) {
            throw new BizException(ErrorCode.APPEAL_WINDOW_CLOSED, "申诉窗口（"
                    + toHours(props.getTrade().getAppealWindow()) + " 小时）已过");
        }
        if (req.content() == null || req.content().isBlank()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "请填写申诉内容");
        }
        List<Long> fileIds = req.evidenceFileIds() == null ? List.of() : req.evidenceFileIds();
        for (Long fileId : fileIds) {
            FileObject file = fileRepository.findById(fileId)
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "证据文件不存在"));
            if (!java.util.Objects.equals(file.getUploaderId(), me)
                    || !FilePurpose.EVIDENCE.name().equals(file.getPurpose())) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "证据须为本人上传的 evidence 类型文件");
            }
        }

        Appeal a = new Appeal();
        a.setSanctionId(sanctionId);
        a.setAppellantId(me);
        a.setContent(req.content().trim());
        a.setEvidenceFileIds(fileIds);
        a.setReviewDueAt(Instant.now().plus(props.getTrade().getReviewSla()));
        a.setStatus(AppealStatus.PENDING);
        a = appealRepository.save(a);
        notifyReviewers(a);
        auditService.record(me, AuditActions.APPEAL_SUBMIT, "appeal", a.getId(), a.getContent(), null);
        return new AppealDto.SubmitResponse(String.valueOf(a.getId()), a.getStatus().name(), a.getReviewDueAt());
    }

    // ---------- 管理端 ----------

    /** 申诉列表（含逾期标记：PENDING 且过复核目标时间）。 */
    @Transactional(readOnly = true)
    public PageResponse<AppealDto.AdminListItem> adminList(String status, PageQuery query) {
        Page<Appeal> page = appealRepository.adminPage(
                status == null || status.isBlank() ? null
                        : AppealStatus.valueOf(status.trim().toUpperCase(java.util.Locale.ROOT)),
                query.toPageable());
        Instant now = Instant.now();
        Map<Long, AppUser> users = new HashMap<>();
        Map<Long, Sanction> sanctions = new HashMap<>();
        List<AppealDto.AdminListItem> items = page.getContent().stream().map(a -> {
            AppUser u = users.computeIfAbsent(a.getAppellantId(),
                    id -> appUserRepository.findById(id).orElse(null));
            Sanction s = sanctions.computeIfAbsent(a.getSanctionId(),
                    id -> sanctionRepository.findById(id).orElse(null));
            return new AppealDto.AdminListItem(
                    String.valueOf(a.getId()), String.valueOf(a.getAppellantId()),
                    u == null ? null : u.getUsername(), u == null ? null : u.getNickname(),
                    s == null ? null : s.getLevel().name(), s == null ? null : s.getSanctionType(),
                    s == null ? null : s.getReason(), a.getContent(),
                    a.getEvidenceFileIds(), a.getSubmittedAt(), a.getReviewDueAt(),
                    a.getStatus() == AppealStatus.PENDING && a.getReviewDueAt().isBefore(now),
                    a.getStatus().name());
        }).toList();
        return PageResponse.of(items, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    /** 复核：UPHELDED 维持 / REDUCED 减轻 / REVERSED 撤销（含账号状态恢复）。 */
    @Transactional
    public void review(long adminId, long appealId, AppealDto.ReviewRequest req) {
        Appeal a = appealRepository.findById(appealId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "申诉不存在"));
        if (a.getStatus() != AppealStatus.PENDING) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "申诉已复核");
        }
        AppealResult result;
        try {
            result = AppealResult.valueOf(req.result() == null ? "" : req.result().trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "result 取值应为 UPHOLDED/REDUCED/REVERSED");
        }
        if ((result == AppealResult.REVERSED || result == AppealResult.REDUCED)
                && (req.note() == null || req.note().isBlank())) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "减轻/撤销必须填写复核意见");
        }
        Sanction s = sanctionRepository.findById(a.getSanctionId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "处罚不存在"));

        switch (result) {
            case UPHOLDED -> {
                // 维持，不改处罚
            }
            case REDUCED -> applyReduced(s, req.reduced());
            case REVERSED -> {
                s.setStatus(SanctionStatus.LIFTED);
                s.setLiftedBy(adminId);
                s.setLiftedAt(Instant.now());
            }
        }
        sanctionRepository.save(s);
        capabilityService.recomputeAccountStatus(s.getUserId());

        a.setStatus(AppealStatus.REVIEWED);
        a.setResult(result);
        a.setReviewNote(req.note() == null ? null : req.note().trim());
        a.setReviewedBy(adminId);
        a.setReviewedAt(Instant.now());
        appealRepository.save(a);

        String title = switch (result) {
            case UPHOLDED -> "申诉复核：维持处罚";
            case REDUCED -> "申诉复核：处罚已减轻";
            case REVERSED -> "申诉复核：处罚已撤销";
        };
        notifier.notify(new NotificationEvent(a.getAppellantId(), "APPEAL_REVIEWED", "APPEAL_REVIEWED:" + a.getId(),
                title, "处罚 " + s.getLevel() + " " + s.getSanctionType() + " 的申诉复核结果为 " + result.name()
                        + (req.note() == null || req.note().isBlank() ? "" : "。意见：" + req.note().trim()),
                "SANCTION", s.getId()));
        auditService.record(adminId, AuditActions.APPEAL_REVIEW, "appeal", a.getId(),
                result + (req.note() == null ? "" : ":" + req.note().trim()), null);
    }

    /** REDUCED：按 reduced {level?, sanctionTypes?, durationDays?} 更新处罚。 */
    private void applyReduced(Sanction s, AppealDto.Reduced reduced) {
        if (reduced == null) {
            return;
        }
        if (reduced.level() != null && !reduced.level().isBlank()) {
            try {
                s.setLevel(SanctionLevel.valueOf(reduced.level().trim().toUpperCase(java.util.Locale.ROOT)));
            } catch (IllegalArgumentException ex) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "level 取值应为 L1/L2/L3/L4");
            }
        }
        if (reduced.durationDays() != null) {
            if (reduced.durationDays() < 1) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "durationDays 应为正数");
            }
            s.setExpiresAt(s.getEffectiveAt().plus(java.time.Duration.ofDays(reduced.durationDays())));
        }
        if (reduced.sanctionTypes() != null && !reduced.sanctionTypes().contains(s.getSanctionType())) {
            s.setStatus(SanctionStatus.LIFTED);
        }
    }

    // ---------- 提醒任务（01 §4 appeal-reminder，1h） ----------

    /** 距申诉截止不足 24h 且未申诉的 ACTIVE 处罚 → 提醒（通知按事件键去重）。 */
    @Transactional(readOnly = true)
    public int remindDeadlines() {
        Instant now = Instant.now();
        Instant soon = now.plus(java.time.Duration.ofHours(24));
        var window = props.getTrade().getAppealWindow();
        List<Sanction> candidates = sanctionRepository.findByStatus(SanctionStatus.ACTIVE).stream()
                .filter(s -> s.getEffectiveAt().plus(window).isAfter(now))
                .filter(s -> !s.getEffectiveAt().plus(window).isAfter(soon))
                .filter(s -> appealRepository.findBySanctionId(s.getId()).isEmpty())
                .toList();
        for (Sanction s : candidates) {
            notifier.notify(new NotificationEvent(s.getUserId(), "APPEAL_DEADLINE", "APPEAL_DEADLINE:" + s.getId(),
                    "申诉截止提醒", "处罚 " + s.getLevel() + " " + s.getSanctionType()
                            + " 的申诉窗口即将关闭，如有异议请尽快提交申诉。",
                    "SANCTION", s.getId()));
        }
        return candidates.size();
    }

    // ---------- 内部 ----------

    private void notifyReviewers(Appeal a) {
        List<AppUser> reviewers = appUserRepository.findByRoleIn(List.of(Role.ADMIN, Role.REVIEWER));
        for (AppUser r : reviewers) {
            notifier.notify(new NotificationEvent(r.getId(), "APPEAL_NEW", "APPEAL_NEW:" + a.getId(),
                    "新申诉待复核", "用户 " + a.getAppellantId() + " 提交对处罚 " + a.getSanctionId()
                            + " 的申诉，复核目标时间 " + a.getReviewDueAt() + "。", "SANCTION", a.getSanctionId()));
        }
    }

    private static String toHours(java.time.Duration d) {
        return String.valueOf(d.toHours());
    }
}
