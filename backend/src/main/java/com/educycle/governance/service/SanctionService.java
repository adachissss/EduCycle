package com.educycle.governance.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.catalog.domain.Availability;
import com.educycle.catalog.domain.Item;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.governance.domain.CaseRecord;
import com.educycle.governance.domain.CaseStatus;
import com.educycle.governance.domain.Sanction;
import com.educycle.governance.domain.SanctionLevel;
import com.educycle.governance.domain.SanctionStatus;
import com.educycle.governance.dto.SanctionDto;
import com.educycle.governance.repository.CaseRecordRepository;
import com.educycle.governance.repository.SanctionRepository;
import com.educycle.infrastructure.audit.AuditActions;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.infrastructure.common.NotificationEvent;
import com.educycle.infrastructure.common.SanctionCodes;
import com.educycle.infrastructure.common.UserNotifier;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 处罚（06 §2.2）：级别矩阵校验、生效效果（下架/账号状态）、撤销、到期。
 * 一条 sanction = 一个限制类型；一次处置可产生多条。
 */
@Service
public class SanctionService {

    /** 各级别允许的限制类型（06 §2.2 表）。 */
    private static final Map<SanctionLevel, Set<String>> ALLOWED_TYPES = Map.of(
            SanctionLevel.L1, Set.of(),
            SanctionLevel.L2, Set.of(SanctionCodes.ITEM_TAKEDOWN, SanctionCodes.PUBLISH_BAN),
            SanctionLevel.L3, Set.of(SanctionCodes.NEW_ORDER_BAN, SanctionCodes.PUBLISH_BAN, SanctionCodes.ITEM_TAKEDOWN),
            SanctionLevel.L4, Set.of(SanctionCodes.ACCOUNT_SUSPENDED, SanctionCodes.ITEM_TAKEDOWN,
                    SanctionCodes.PUBLISH_BAN, SanctionCodes.NEW_ORDER_BAN));

    private final SanctionRepository sanctionRepository;
    private final CaseRecordRepository caseRepository;
    private final AppUserRepository appUserRepository;
    private final ItemRepository itemRepository;
    private final UserCapabilityService capabilityService;
    private final UserNotifier notifier;
    private final AuditService auditService;

    public SanctionService(SanctionRepository sanctionRepository,
                           CaseRecordRepository caseRepository,
                           AppUserRepository appUserRepository,
                           ItemRepository itemRepository,
                           UserCapabilityService capabilityService,
                           UserNotifier notifier,
                           AuditService auditService) {
        this.sanctionRepository = sanctionRepository;
        this.caseRepository = caseRepository;
        this.appUserRepository = appUserRepository;
        this.itemRepository = itemRepository;
        this.capabilityService = capabilityService;
        this.notifier = notifier;
        this.auditService = auditService;
    }

    // ---------- 学生端 ----------

    /** 我的处罚：active + 30 天内非生效。 */
    @Transactional(readOnly = true)
    public SanctionDto.MeResponse me(long me) {
        Instant now = Instant.now();
        List<Sanction> active = capabilityService.findActiveSanctions(me);
        List<Sanction> recent = sanctionRepository
                .findByUserIdOrderByEffectiveAtDescIdDesc(me).stream()
                .filter(s -> s.getStatus() != SanctionStatus.ACTIVE)
                .filter(s -> within(s, now, Duration.ofDays(30)))
                .toList();
        return new SanctionDto.MeResponse(active.stream().map(SanctionService::toItem).toList(),
                recent.stream().map(SanctionService::toItem).toList());
    }

    private static boolean within(Sanction s, Instant now, Duration window) {
        Instant ref = s.getLiftedAt() != null ? s.getLiftedAt()
                : s.getExpiresAt() != null ? s.getExpiresAt() : s.getCreatedAt();
        return !ref.isBefore(now.minus(window));
    }

    private static SanctionDto.SanctionItem toItem(Sanction s) {
        return new SanctionDto.SanctionItem(String.valueOf(s.getId()), s.getLevel().name(),
                s.getSanctionType(), s.getReason(), s.getEffectiveAt(), s.getExpiresAt());
    }

    // ---------- 管理端 ----------

    /** 后台处罚列表。 */
    @Transactional(readOnly = true)
    public PageResponse<SanctionDto.AdminListItem> adminList(String status, Long userId, PageQuery query) {
        Page<Sanction> page = sanctionRepository.adminPage(
                parseStatus(status), userId, query.toPageable());
        Map<Long, AppUser> users = new HashMap<>();
        List<SanctionDto.AdminListItem> items = page.getContent().stream().map(s -> {
            AppUser u = users.computeIfAbsent(s.getUserId(),
                    id -> appUserRepository.findById(id).orElse(null));
            return new SanctionDto.AdminListItem(
                    String.valueOf(s.getId()), String.valueOf(s.getUserId()),
                    u == null ? null : u.getUsername(), s.getLevel().name(), s.getSanctionType(),
                    s.getReason(), s.getStatus().name(), s.getEffectiveAt(), s.getExpiresAt(),
                    s.getCaseId() == null ? null : String.valueOf(s.getCaseId()), s.getCreatedAt());
        }).toList();
        return PageResponse.of(items, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    /**
     * 对案件相关用户处罚：级别矩阵 + 期限校验；
     * ITEM_TAKEDOWN 批量下架、ACCOUNT_SUSPENDED 改账号状态（同事务）。
     */
    @Transactional
    public List<Long> issue(long adminId, long caseId, String levelName, List<String> types,
                            String reason, Integer durationDays) {
        CaseRecord c = caseRepository.findById(caseId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "案件不存在"));
        if (c.getTargetUserId() == null) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "案件缺少被处置用户");
        }
        SanctionLevel level = parseLevel(levelName);
        if (reason == null || reason.isBlank()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "处罚必须填写理由");
        }
        List<String> effective = types == null ? List.of() : types;
        if (level == SanctionLevel.L1) {
            if (!effective.isEmpty()) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "L1 仅提醒整改，不附加限制类型");
            }
            auditService.record(adminId, AuditActions.SANCTION_ISSUE, "case", caseId,
                    "L1:" + reason, Map.of("userId", c.getTargetUserId()));
            return List.of();
        }
        if (effective.isEmpty()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "L2 及以上必须指定限制类型");
        }
        for (String t : effective) {
            if (!ALLOWED_TYPES.get(level).contains(t)) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, level + " 不适用限制类型 " + t);
            }
        }
        Instant expires = switch (level) {
            case L2 -> {
                if (durationDays == null || durationDays < 1 || durationDays > 3) {
                    throw new BizException(ErrorCode.VALIDATION_ERROR, "L2 期限为 1-3 天");
                }
                yield Instant.now().plus(Duration.ofDays(durationDays));
            }
            case L3 -> Instant.now().plus(Duration.ofDays(7));
            case L4 -> null; // 至人工撤销
            default -> throw new IllegalStateException(level.name());
        };

        long userId = c.getTargetUserId();
        List<Long> ids = new java.util.ArrayList<>();
        for (String t : effective) {
            Sanction s = new Sanction();
            s.setUserId(userId);
            s.setCaseId(caseId);
            s.setLevel(level);
            s.setSanctionType(t);
            s.setReason(reason.trim());
            s.setEffectiveAt(Instant.now());
            s.setExpiresAt(expires);
            s.setStatus(SanctionStatus.ACTIVE);
            s.setCreatedBy(adminId);
            s = sanctionRepository.save(s);
            ids.add(s.getId());
            // 生效效果（同事务）
            if (SanctionCodes.ITEM_TAKEDOWN.equals(t)) {
                takedownItems(userId, adminId, caseId);
            }
        }
        capabilityService.recomputeAccountStatus(userId);
        notifier.notify(new NotificationEvent(userId, "SANCTION_ISSUED", "SANCTION_ISSUED:" + caseId,
                "账号处罚", "你收到 " + level + " 处罚：" + String.join("、", effective) + "。理由：" + reason.trim(),
                "CASE", caseId));
        auditService.record(adminId, AuditActions.SANCTION_ISSUE, "case", caseId,
                level + ":" + String.join(",", effective) + ":" + reason.trim(),
                Map.of("userId", userId, "sanctionIds", ids));
        return ids;
    }

    /** ITEM_TAKEDOWN：该用户所有 AVAILABLE 商品置 OFF_SHELF（审计留痕）。 */
    private void takedownItems(long userId, long adminId, long caseId) {
        List<Item> items = itemRepository.findByOwnerIdAndAvailability(userId, Availability.AVAILABLE);
        for (Item item : items) {
            item.setAvailability(Availability.OFF_SHELF);
            itemRepository.save(item);
            auditService.record(adminId, AuditActions.ITEM_TAKE_DOWN, "item", item.getId(),
                    "处罚批量下架（案件 " + caseId + "）", Map.of("sanctionCase", caseId));
        }
    }

    /** 撤销：ACTIVE → LIFTED，同事务重算账号状态。 */
    @Transactional
    public void lift(long adminId, long sanctionId, String reason) {
        Sanction s = sanctionRepository.findById(sanctionId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "处罚不存在"));
        if (s.getStatus() != SanctionStatus.ACTIVE) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "处罚已非生效状态");
        }
        if (reason == null || reason.isBlank()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "撤销必须填写理由");
        }
        s.setStatus(SanctionStatus.LIFTED);
        s.setLiftedBy(adminId);
        s.setLiftedAt(Instant.now());
        sanctionRepository.save(s);
        capabilityService.recomputeAccountStatus(s.getUserId());
        notifier.notify(new NotificationEvent(s.getUserId(), "SANCTION_LIFTED", "SANCTION_LIFTED:" + s.getId(),
                "处罚已撤销", "处罚 " + s.getLevel() + " " + s.getSanctionType() + " 已提前撤销。理由：" + reason.trim(),
                "SANCTION", s.getId()));
        auditService.record(adminId, AuditActions.SANCTION_LIFT, "sanction", s.getId(), reason.trim(), null);
    }

    // ---------- 到期任务（01 §4 sanction-expire） ----------

    /** ACTIVE 且过 expires_at → EXPIRED；按用户重算账号状态。 */
    @Transactional
    public int expireNow() {
        Instant now = Instant.now();
        List<Sanction> expired = sanctionRepository
                .findByStatusAndExpiresAtIsNotNullAndExpiresAtLessThanEqual(SanctionStatus.ACTIVE, now);
        Set<Long> users = new java.util.HashSet<>();
        for (Sanction s : expired) {
            s.setStatus(SanctionStatus.EXPIRED);
            sanctionRepository.save(s);
            users.add(s.getUserId());
        }
        users.forEach(capabilityService::recomputeAccountStatus);
        return expired.size();
    }

    // ---------- 内部 ----------

    private static SanctionLevel parseLevel(String value) {
        try {
            return SanctionLevel.valueOf(value == null ? "" : value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "level 取值应为 L1/L2/L3/L4");
        }
    }

    private static SanctionStatus parseStatus(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return SanctionStatus.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "status 取值应为 ACTIVE/EXPIRED/LIFTED");
        }
    }
}
