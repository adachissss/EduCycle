package com.educycle.governance.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.governance.domain.Appeal;
import com.educycle.governance.domain.CaseKind;
import com.educycle.governance.domain.CaseRefType;
import com.educycle.governance.domain.CaseRecord;
import com.educycle.governance.domain.CaseStatus;
import com.educycle.governance.domain.ReasonType;
import com.educycle.governance.domain.Sanction;
import com.educycle.catalog.domain.Item;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.governance.dto.CaseDto;
import com.educycle.messaging.domain.ChatMessage;
import com.educycle.messaging.repository.ChatMessageRepository;
import com.educycle.governance.repository.AppealRepository;
import com.educycle.governance.repository.CaseRecordRepository;
import com.educycle.governance.security.CaseEvidenceFileRule;
import com.educycle.governance.security.CaseEvidenceFileRule;
import com.educycle.governance.repository.SanctionRepository;
import com.educycle.infrastructure.audit.AuditActions;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.NotificationEvent;
import com.educycle.infrastructure.common.UserNotifier;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.file.FileObject;
import com.educycle.infrastructure.file.FilePurpose;
import com.educycle.infrastructure.file.FileObjectRepository;
import com.educycle.infrastructure.file.FileService;
import com.educycle.infrastructure.ratelimit.RateLimiter;
import com.educycle.infrastructure.ratelimit.RateLimitScenario;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.trade.domain.FundRecord;
import com.educycle.trade.domain.OrderEvent;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.repository.FundRecordRepository;
import com.educycle.trade.repository.OrderEventRepository;
import com.educycle.trade.repository.TradeOrderRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 案件（06 §2.1/§2.2）：举报 / 纠纷 + 后台处置。 */
@Service
public class CaseService {

    private static final List<CaseStatus> OPEN_STATUSES = List.of(CaseStatus.OPEN, CaseStatus.PROCESSING);

    private final CaseRecordRepository caseRepository;
    private final AppUserRepository appUserRepository;
    private final ItemRepository itemRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final FileObjectRepository fileRepository;
    private final FileService fileService;
    private final TradeOrderRepository orderRepository;
    private final OrderEventRepository orderEventRepository;
    private final FundRecordRepository fundRepository;
    private final SanctionRepository sanctionRepository;
    private final AppealRepository appealRepository;
    private final com.educycle.demand.repository.RentalDemandRepository demandRepository;
    private final UserCapabilityService capabilityService;
    private final RateLimiter rateLimiter;
    private final UserNotifier notifier;
    private final AuditService auditService;
    private final com.educycle.infrastructure.file.FileAttachmentRepository attachmentRepository;
    private final com.educycle.trade.service.TradeCompletionService completionService;

    public CaseService(CaseRecordRepository caseRepository,
                       AppUserRepository appUserRepository,
                       ItemRepository itemRepository,
                       ChatMessageRepository chatMessageRepository,
                       FileObjectRepository fileRepository,
                       FileService fileService,
                       TradeOrderRepository orderRepository,
                       OrderEventRepository orderEventRepository,
                       FundRecordRepository fundRepository,
                       SanctionRepository sanctionRepository,
                       AppealRepository appealRepository,
                       com.educycle.demand.repository.RentalDemandRepository demandRepository,
                       UserCapabilityService capabilityService,
                       RateLimiter rateLimiter,
                       UserNotifier notifier,
                       AuditService auditService,
                       com.educycle.infrastructure.file.FileAttachmentRepository attachmentRepository,
                       com.educycle.trade.service.TradeCompletionService completionService) {
        this.caseRepository = caseRepository;
        this.appUserRepository = appUserRepository;
        this.itemRepository = itemRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.fileRepository = fileRepository;
        this.fileService = fileService;
        this.orderRepository = orderRepository;
        this.orderEventRepository = orderEventRepository;
        this.fundRepository = fundRepository;
        this.sanctionRepository = sanctionRepository;
        this.appealRepository = appealRepository;
        this.demandRepository = demandRepository;
        this.capabilityService = capabilityService;
        this.rateLimiter = rateLimiter;
        this.notifier = notifier;
        this.auditService = auditService;
        this.attachmentRepository = attachmentRepository;
        this.completionService = completionService;
    }

    // ---------- 学生端（06 §2.1） ----------

    /** 举报 / 发起纠纷：限流 5 次/天；DISPUTE 必须订单参与者。 */
    @Transactional
    public CaseDto.CreateResponse create(long me, CaseDto.CreateRequest req) {
        AppUser user = appUserRepository.findById(me)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
        capabilityService.requireCanPerform(user);
        if (user.getAuthStatus() != AuthStatus.VERIFIED) {
            throw new BizException(ErrorCode.VERIFICATION_REQUIRED, "需认证通过后才能举报/发起纠纷");
        }
        rateLimiter.check(RateLimitScenario.CASE_CREATE, String.valueOf(me));

        CaseKind kind = parseEnum(CaseKind.class, req.kind(), "kind");
        CaseRefType refType = parseEnum(CaseRefType.class, req.targetType(), "targetType");
        ReasonType reasonType = parseEnum(ReasonType.class, req.reasonType(), "reasonType");
        if (req.description() == null || req.description().isBlank()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "请填写描述");
        }

        TradeOrder order = null;
        Long targetUserId = null;
        if (kind == CaseKind.DISPUTE) {
            if (refType != CaseRefType.ORDER) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "纠纷对象必须为 ORDER");
            }
            order = orderRepository.lockById(req.targetId())
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "订单不存在"));
            if (!order.isParticipant(me)) {
                throw new BizException(ErrorCode.FORBIDDEN, "仅订单参与者可发起纠纷");
            }
            targetUserId = order.getBuyerId().equals(me) ? order.getOwnerId() : order.getBuyerId();
        } else {
            targetUserId = resolveTargetUser(refType, req.targetId(), me);
        }

        // 证据文件：本人上传的 evidence 类型
        List<Long> fileIds = req.evidenceFileIds() == null ? List.of() : req.evidenceFileIds();
        for (Long fileId : fileIds) {
            FileObject file = fileRepository.findById(fileId)
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "证据文件不存在"));
            if (!java.util.Objects.equals(file.getUploaderId(), me)
                    || !FilePurpose.EVIDENCE.name().equals(file.getPurpose())) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "证据须为本人上传的 evidence 类型文件");
            }
        }

        CaseRecord c = new CaseRecord();
        c.setKind(kind);
        c.setReporterId(me);
        c.setTargetUserId(targetUserId);
        c.setRefType(refType);
        c.setRefId(req.targetId());
        c.setOrderId(order == null ? null : order.getId());
        c.setReasonType(reasonType);
        c.setDescription(req.description().trim());
        c.setStatus(CaseStatus.OPEN);
        c = caseRepository.save(c);
        for (int i = 0; i < fileIds.size(); i++) {
            fileService.bind(fileIds.get(i), CaseEvidenceFileRule.BUSINESS_TYPE, c.getId(), i, me);
        }

        // DISPUTE 联动：订单争议标记（行锁后重算）+ 事件 + 通知对方
        if (order != null) {
            recomputeOrderDisputeFlag(order);
            recordOrderEvent(order, "DISPUTE_OPENED", me, req.description().trim());
            notifyUser(targetUserId, "DISPUTE_OPENED", "DISPUTE_OPENED:" + c.getId(),
                    "订单存在履约纠纷", "订单 " + order.getOrderNo() + " 存在纠纷，已通知平台介入。",
                    "ORDER", order.getId());
        } else if (targetUserId != null) {
            notifyUser(targetUserId, "CASE_CREATED", "CASE_CREATED:" + c.getId(),
                    "你被举报", "你的 " + refType + " 被举报（" + reasonType.name() + "），请留意处理结果。",
                    "CASE", c.getId());
        }
        auditService.record(me, AuditActions.CASE_CREATE, "case", c.getId(), reasonType.name(), null);
        return new CaseDto.CreateResponse(String.valueOf(c.getId()), c.getStatus().name());
    }

    /** 我的案件：REPORTED 我发起的 / INVOLVED 涉及我的。 */
    @Transactional(readOnly = true)
    public PageResponse<CaseDto.ListItem> mine(long me, String tab, PageQuery query) {
        Page<CaseRecord> page = switch (tab == null ? "" : tab.trim().toUpperCase(java.util.Locale.ROOT)) {
            case "", "REPORTED" -> caseRepository.reportedBy(me, query.toPageable());
            case "INVOLVED" -> caseRepository.involving(me, query.toPageable());
            default -> throw new BizException(ErrorCode.VALIDATION_ERROR, "tab 取值应为 REPORTED 或 INVOLVED");
        };
        List<CaseDto.ListItem> items = page.getContent().stream().map(c -> {
            AppUser reporter = userOf(c.getReporterId());
            return new CaseDto.ListItem(
                    String.valueOf(c.getId()), c.getKind().name(), c.getReasonType().name(),
                    c.getStatus().name(), String.valueOf(c.getRefType()), String.valueOf(c.getRefId()),
                    c.getOrderId() == null ? null : String.valueOf(c.getOrderId()),
                    reporter == null ? null : String.valueOf(reporter.getId()),
                    reporter == null ? null : reporter.getNickname(),
                    c.getDescription(), c.getCreatedAt());
        }).toList();
        return PageResponse.of(items, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    /** 案件详情：发起人 / 被举报人 / 订单参与者 / 后台。 */
    @Transactional(readOnly = true)
    public CaseDto.DetailResponse detail(long viewerId, long caseId, boolean backend) {
        CaseRecord c = requireCase(caseId);
        if (!backend && !canView(c, viewerId)) {
            throw new BizException(ErrorCode.NOT_FOUND, "案件不存在");
        }
        AppUser reporter = userOf(c.getReporterId());
        AppUser target = c.getTargetUserId() == null ? null : userOf(c.getTargetUserId());
        TradeOrder order = c.getOrderId() == null ? null : orderRepository.findById(c.getOrderId()).orElse(null);
        List<Long> evidence = fileIdsOf(c.getId());
        return new CaseDto.DetailResponse(
                String.valueOf(c.getId()), c.getKind().name(), c.getRefType().name(),
                String.valueOf(c.getRefId()), c.getReasonType().name(), c.getDescription(),
                c.getStatus().name(), c.getResult(),
                reporter == null ? null : new CaseDto.UserBrief(String.valueOf(reporter.getId()), reporter.getNickname()),
                target == null ? null : new CaseDto.UserBrief(String.valueOf(target.getId()), target.getNickname()),
                order == null ? null
                        : new CaseDto.OrderBrief(String.valueOf(order.getId()), order.getOrderNo(), order.getStage().name()),
                evidence, c.getCreatedAt(), c.getResolvedAt());
    }

    // ---------- 管理端（06 §2.2） ----------

    /** 案件列表（含证据计数）。 */
    @Transactional(readOnly = true)
    public PageResponse<CaseDto.AdminListItem> adminList(String kind, String status, String reasonType, PageQuery query) {
        Page<CaseRecord> page = caseRepository.adminPage(
                parseEnumNullable(CaseKind.class, kind),
                parseEnumNullable(CaseStatus.class, status),
                parseEnumNullable(ReasonType.class, reasonType),
                query.toPageable());
        Map<Long, Long> evidenceCount = evidenceCounts(page.getContent().stream().map(CaseRecord::getId).toList());
        List<CaseDto.AdminListItem> items = page.getContent().stream().map(c -> {
            AppUser reporter = userOf(c.getReporterId());
            AppUser target = c.getTargetUserId() == null ? null : userOf(c.getTargetUserId());
            return new CaseDto.AdminListItem(
                    String.valueOf(c.getId()), c.getKind().name(), c.getReasonType().name(),
                    c.getStatus().name(), String.valueOf(c.getRefType()), String.valueOf(c.getRefId()),
                    c.getOrderId() == null ? null : String.valueOf(c.getOrderId()),
                    c.getReporterId(), reporter == null ? null : reporter.getNickname(),
                    c.getTargetUserId(), target == null ? null : target.getNickname(),
                    c.getDescription(),
                    evidenceCount.getOrDefault(c.getId(), 0L), c.getCreatedAt());
        }).toList();
        return PageResponse.of(items, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    /** 案件详情：学生端字段 + 证据 + 关联处罚/申诉 + 订单事件流；查看证据记审计。 */
    @Transactional
    public CaseDto.AdminDetailResponse adminDetail(long adminId, long caseId) {
        CaseRecord c = requireCase(caseId);
        List<Long> evidence = fileIdsOf(c.getId());
        if (!evidence.isEmpty()) {
            auditService.record(adminId, AuditActions.FILE_SENSITIVE_VIEW, "case", c.getId(), "查看案件证据", null);
        }
        List<Sanction> sanctions = sanctionRepository.findByCaseIdOrderByCreatedAtAscIdAsc(c.getId());
        Map<Long, Appeal> appeals = new HashMap<>();
        for (Sanction s : sanctions) {
            appealRepository.findBySanctionId(s.getId()).ifPresent(a -> appeals.put(s.getId(), a));
        }
        List<OrderEvent> events = c.getOrderId() == null ? List.of()
                : orderEventRepository.findLatest(c.getOrderId(), PageRequest.of(0, 50));
        List<Long> sanctionIds = sanctions.stream().map(Sanction::getId).toList();
        CaseDto.DetailResponse base = detail(c.getReporterId(), caseId, true);
        return new CaseDto.AdminDetailResponse(
                base, evidence,
                sanctions.stream()
                        .map(s -> new CaseDto.SanctionBrief(String.valueOf(s.getId()), s.getLevel().name(),
                                s.getSanctionType(), s.getReason(), s.getStatus().name(),
                                s.getExpiresAt(), s.getEffectiveAt()))
                        .toList(),
                appeals.values().stream()
                        .map(a -> new CaseDto.AppealBrief(String.valueOf(a.getId()), a.getSanctionId(),
                                a.getContent(), a.getStatus().name(), a.getResult() == null ? null : a.getResult().name(),
                                a.getReviewNote(), a.getSubmittedAt()))
                        .toList(),
                events.stream()
                        .map(e -> new CaseDto.EventBrief(String.valueOf(e.getId()), e.getEventType(),
                                e.getFromStage(), e.getToStage(), e.getReason(), e.getCreatedAt()))
                        .toList(),
                sanctionIds);
    }

    /**
     * 处置：OPEN/PROCESSING → PROCESSING/RESOLVED/DISMISSED；
     * 结案重算订单 dispute_flag（无未决案件且无款项异议 → false）+ 事件 + 通知双方。
     */
    @Transactional
    public void process(long adminId, long caseId, String statusName, String result) {
        CaseRecord c = requireCase(caseId);
        CaseStatus to = parseEnum(CaseStatus.class, statusName, "status");
        if (to == CaseStatus.OPEN) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "处置目标状态不能为 OPEN");
        }
        if (c.getStatus() == CaseStatus.RESOLVED || c.getStatus() == CaseStatus.DISMISSED) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "案件已结案");
        }
        c.setStatus(to);
        if (to == CaseStatus.RESOLVED || to == CaseStatus.DISMISSED) {
            if (result == null || result.isBlank()) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "结案必须填写处理结果");
            }
            c.setResult(result.trim());
            c.setResolvedBy(adminId);
            c.setResolvedAt(Instant.now());
        }
        caseRepository.save(c);

        if (c.getOrderId() != null) {
            TradeOrder order = orderRepository.lockById(c.getOrderId())
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "订单不存在"));
            boolean closed = to == CaseStatus.RESOLVED || to == CaseStatus.DISMISSED;
            if (closed) {
                recomputeOrderDisputeFlag(order);
                completionService.evaluate(order.getId());
                recordOrderEvent(order, "DISPUTE_RESOLVED", adminId, result.trim());
                notifyUser(order.getBuyerId(), "CASE_RESOLVED", "CASE_RESOLVED:" + c.getId(),
                        "订单纠纷已处理", "订单 " + order.getOrderNo() + " 的纠纷案件已处理：" + result.trim(),
                        "ORDER", order.getId());
                notifyUser(order.getOwnerId(), "CASE_RESOLVED", "CASE_RESOLVED_OWNER:" + c.getId(),
                        "订单纠纷已处理", "订单 " + order.getOrderNo() + " 的纠纷案件已处理：" + result.trim(),
                        "ORDER", order.getId());
            }
        }
        auditService.record(adminId, AuditActions.CASE_PROCESS, "case", c.getId(),
                to.name() + (c.getResult() == null ? "" : ":" + c.getResult()), null);
    }

    /** dispute_flag 重算：存在未决纠纷案件或有争议款项 → true，否则 false（款项 resolve 亦调用）。 */
    public void recomputeOrderDisputeFlag(TradeOrder order) {
        boolean openCases = caseRepository.countByOrderIdAndStatusIn(order.getId(), OPEN_STATUSES) > 0;
        boolean disputedFund = fundRepository.findByOrderIdAndDisputedTrue(order.getId()).stream()
                .anyMatch(FundRecord::getDisputed);
        order.setDisputeFlag(openCases || disputedFund);
        orderRepository.save(order);
    }

    // ---------- 内部 ----------

    /** 内容举报的被处置用户：商品发布者 / 消息发送者 / 用户本人 / 订单买家。 */
    private Long resolveTargetUser(CaseRefType refType, long targetId, long me) {
        return switch (refType) {
            case ITEM -> {
                Item item = itemRepository.findById(targetId)
                        .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "商品不存在"));
                if (item.getOwnerId().equals(me)) {
                    throw new BizException(ErrorCode.VALIDATION_ERROR, "不能举报自己的商品");
                }
                yield item.getOwnerId();
            }
            case MESSAGE -> chatMessageRepository.findById(targetId)
                    .map(ChatMessage::getSenderId)
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "消息不存在"));
            case USER -> {
                if (targetId == me) {
                    throw new BizException(ErrorCode.VALIDATION_ERROR, "不能举报自己");
                }
                appUserRepository.findById(targetId)
                        .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "被举报用户不存在"));
                yield targetId;
            }
            case ORDER -> {
                TradeOrder o = orderRepository.findById(targetId)
                        .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "订单不存在"));
                yield o.getBuyerId().equals(me) ? o.getOwnerId() : o.getBuyerId();
            }
            case DEMAND -> {
                com.educycle.demand.domain.RentalDemand demand =
                        demandRepository.findById(targetId)
                                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "求租需求不存在"));
                if (demand.getPublisherId().equals(me)) {
                    throw new BizException(ErrorCode.VALIDATION_ERROR, "不能举报自己的求租需求");
                }
                yield demand.getPublisherId();
            }
        };
    }

    private boolean canView(CaseRecord c, long viewerId) {
        if (c.getReporterId().equals(viewerId) || java.util.Objects.equals(c.getTargetUserId(), viewerId)) {
            return true;
        }
        if (c.getOrderId() != null) {
            Optional<TradeOrder> order = orderRepository.findById(c.getOrderId());
            if (order.isPresent() && order.get().isParticipant(viewerId)) {
                return true;
            }
        }
        if (c.getRefType() == CaseRefType.DEMAND) {
            return demandRepository.findById(c.getRefId())
                    .map(d -> d.getPublisherId().equals(viewerId))
                    .orElse(false);
        }
        return false;
    }

    private CaseRecord requireCase(long caseId) {
        return caseRepository.findById(caseId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "案件不存在"));
    }

    private AppUser userOf(Long userId) {
        return userId == null ? null : appUserRepository.findById(userId).orElse(null);
    }

    private List<Long> fileIdsOf(Long caseId) {
        return attachmentRepository.findFileIdsByBusinessTypeAndBusinessIdIn("case_evidence", List.of(caseId)).stream()
                .map(row -> (Long) row[1])
                .toList();
    }

    private Map<Long, Long> evidenceCounts(List<Long> caseIds) {
        if (caseIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, Long> counts = new HashMap<>();
        for (Object[] row : attachmentRepository.findFileIdsByBusinessTypeAndBusinessIdIn("case_evidence", caseIds)) {
            counts.merge((Long) row[0], 1L, Long::sum);
        }
        return counts;
    }

    private void recordOrderEvent(TradeOrder order, String eventType, Long actorId, String reason) {
        OrderEvent e = new OrderEvent();
        e.setOrderId(order.getId());
        e.setEventType(eventType);
        e.setFromStage(order.getStage().name());
        e.setToStage(order.getStage().name());
        e.setActorId(actorId);
        e.setReason(reason);
        orderEventRepository.save(e);
    }

    private void notifyUser(long userId, String type, String eventKey, String title, String content,
                            String refType, Long refId) {
        notifier.notify(new NotificationEvent(userId, type, eventKey, title, content, refType, refId));
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, String field) {
        if (value == null || value.isBlank()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 不能为空");
        }
        return parseEnumNullable(type, value);
    }

    private static <E extends Enum<E>> E parseEnumNullable(Class<E> type, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, value + " 取值非法");
        }
    }
}
