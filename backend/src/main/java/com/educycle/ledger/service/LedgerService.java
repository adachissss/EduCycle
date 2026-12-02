package com.educycle.ledger.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.infrastructure.audit.AuditActions;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.infrastructure.config.EduCycleProperties;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.file.FileObject;
import com.educycle.infrastructure.file.FileObjectRepository;
import com.educycle.infrastructure.file.FilePurpose;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.ledger.domain.LedgerDirection;
import com.educycle.ledger.domain.ServiceLedger;
import com.educycle.ledger.dto.LedgerDto;
import com.educycle.ledger.repository.ServiceLedgerRepository;
import com.educycle.ledger.repository.ServiceLedgerRepository.FundRow;
import com.educycle.ledger.repository.ServiceLedgerRepository.ServiceRow;
import com.educycle.trade.domain.FundConfirmState;
import com.educycle.trade.domain.FundConfirmation;
import com.educycle.trade.domain.FundRecord;
import com.educycle.trade.domain.FundType;
import com.educycle.trade.repository.FundConfirmationRepository;
import com.educycle.trade.repository.FundRecordRepository;
import com.educycle.trade.repository.TradeOrderRepository;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.educycle.infrastructure.persistence.DatabaseTime.fromUtc;

/**
 * 服务台账（07 §2/§3）：线下款项核对、服务收支查询、手工录入成本。
 * 写入规则：INCOME 只由服务费款项结清产生（05 完成判定同事务 upsert）；
 * 手工录入只允许 EXPENSE。
 */
@Service
public class LedgerService {

    static final int ITEM_NAME_MAX = 64;

    private final ServiceLedgerRepository ledgerRepository;
    private final FundRecordRepository fundRepository;
    private final FundConfirmationRepository fundConfirmationRepository;
    private final TradeOrderRepository orderRepository;
    private final AppUserRepository userRepository;
    private final FileObjectRepository fileRepository;
    private final EduCycleProperties props;
    private final AuditService auditService;

    public LedgerService(ServiceLedgerRepository ledgerRepository,
                         FundRecordRepository fundRepository,
                         FundConfirmationRepository fundConfirmationRepository,
                         TradeOrderRepository orderRepository,
                         AppUserRepository userRepository,
                         FileObjectRepository fileRepository,
                         EduCycleProperties props,
                         AuditService auditService) {
        this.ledgerRepository = ledgerRepository;
        this.fundRepository = fundRepository;
        this.fundConfirmationRepository = fundConfirmationRepository;
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.fileRepository = fileRepository;
        this.props = props;
        this.auditService = auditService;
    }

    // ---------- 查询（07 §2.1） ----------

    @Transactional(readOnly = true)
    public PageResponse<LedgerDto.FundItem> fundsPage(long actorId, LocalDate from, LocalDate to,
                                                      String fundType, String orderNo,
                                                      String settlement, Boolean confirmed,
                                                      PageQuery query) {
        if (fundType != null && !fundType.isBlank()) {
            try {
                FundType.valueOf(fundType.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "fundType 取值无效");
            }
        }
        if (settlement != null && !settlement.isBlank()) {
            try {
                com.educycle.trade.domain.SettlementMethod.valueOf(
                        settlement.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "settlement 取值无效");
            }
        }
        var window = window(from, to);
        Page<FundRow> page = ledgerRepository.fundsPage(
                window.from(), window.to(),
                fundType == null ? null : fundType.trim().toUpperCase(java.util.Locale.ROOT),
                blankToNull(orderNo),
                settlement == null ? null : settlement.trim().toUpperCase(java.util.Locale.ROOT),
                Boolean.TRUE.equals(confirmed), query.toPageable());
        List<LedgerDto.FundItem> items = new ArrayList<>();
        for (FundRow r : page.getContent()) {
            items.add(new LedgerDto.FundItem(r.getOrderNo(), String.valueOf(r.getFundId()),
                    r.getFundType(), r.getAmountCents(), r.getPayerNickname(), r.getPayeeNickname(),
                    r.getSettlement(), r.getDueContext(), fromUtc(r.getPayerDeclaredAt()),
                    fromUtc(r.getPayeeConfirmedAt()), r.getNote()));
        }
        return PageResponse.of(items, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    @Transactional(readOnly = true)
    public PageResponse<LedgerDto.ServiceItem> servicePage(long actorId, LocalDate from, LocalDate to,
                                                           String direction, PageQuery query) {
        if (direction != null && !direction.isBlank()) {
            try {
                LedgerDirection.valueOf(direction.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "direction 取值应为 INCOME 或 EXPENSE");
            }
        }
        var window = window(from, to);
        Page<ServiceRow> page = ledgerRepository.servicePage(window.from(), window.to(),
                direction == null ? null : direction.trim().toUpperCase(java.util.Locale.ROOT),
                query.toPageable());
        List<LedgerDto.ServiceItem> items = new ArrayList<>();
        for (ServiceRow r : page.getContent()) {
            items.add(toServiceItem(r));
        }
        return PageResponse.of(items, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    // ---------- 手工录入成本（07 §2.1） ----------

    /** 录入成本：只允许 EXPENSE；须附凭证或说明；记审计。 */
    @Transactional
    public LedgerDto.ServiceItem recordExpense(long actorId, LedgerDto.ExpenseRequest req) {
        if (req.evidenceFileId() == null
                && (req.note() == null || req.note().isBlank())) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "须附凭证或说明");
        }
        AppUser provider = userRepository.findById(req.providerId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "服务提供者不存在"));
        AppUser payee = userRepository.findById(req.payeeId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "收款人不存在"));
        if (req.orderId() != null && !orderRepository.existsById(req.orderId())) {
            throw new BizException(ErrorCode.NOT_FOUND, "关联订单不存在");
        }
        Long evidenceId = req.evidenceFileId();
        if (evidenceId != null) {
            FileObject file = fileRepository.findById(evidenceId)
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "凭证文件不存在"));
            if (!FilePurpose.EVIDENCE.name().equals(file.getPurpose())) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "凭证文件须为 evidence 用途上传");
            }
        }
        ServiceLedger row = new ServiceLedger();
        row.setItemName(req.itemName().trim());
        row.setDirection(LedgerDirection.EXPENSE);
        row.setAmountCents(req.amountCents());
        row.setOrderId(req.orderId());
        row.setProviderId(provider.getId());
        row.setPayeeId(payee.getId());
        row.setConfirmedBy(actorId);
        row.setEvidenceFileId(evidenceId);
        row.setNote(req.note() == null ? "" : req.note().trim());
        ServiceLedger saved = ledgerRepository.saveAndFlush(row);
        auditService.record(actorId, AuditActions.LEDGER_EXPENSE_RECORD, "ledger", saved.getId(), null,
                Map.of("amountCents", req.amountCents(), "itemName", saved.getItemName()));
        return toServiceItem(saved, provider.getNickname(), payee.getNickname(),
                actorNickname(actorId));
    }

    // ---------- 05 完成判定同事务入账（07 §1 写入规则） ----------

    /**
     * SERVICE_FEE 款项结清、收款方为平台运营账号时入账平台收入；
     * fund_id 唯一约束保证同一业务来源唯一入账。非平台收款或未结清时空操作。
     */
    @Transactional
    public void recordServiceFeeOnCompletion(long orderId) {
        Long serviceUid = props.getPlatform().getServiceUid();
        if (serviceUid == null) {
            return;
        }
        List<FundRecord> funds = fundRepository.findByOrderIdOrderByCreatedAtAscIdAsc(orderId);
        List<FundRecord> serviceFees = funds.stream()
                .filter(f -> f.getFundType() == FundType.SERVICE_FEE && serviceUid.equals(f.getPayeeId()))
                .toList();
        if (serviceFees.isEmpty()) {
            return;
        }
        List<Long> ids = funds.stream().map(FundRecord::getId).toList();
        Map<Long, List<FundConfirmation>> rows = new HashMap<>();
        for (FundConfirmation c : fundConfirmationRepository.findByFundIdIn(ids)) {
            rows.computeIfAbsent(c.getFundId(), k -> new ArrayList<>()).add(c);
        }
        for (FundRecord fee : serviceFees) {
            if (ledgerRepository.existsByFundId(fee.getId())) {
                continue;
            }
            if (!settled(fee, rows.getOrDefault(fee.getId(), List.of()))) {
                continue;
            }
            ServiceLedger row = new ServiceLedger();
            row.setItemName(blankToNull(fee.getNote()) == null ? "服务费" : fee.getNote());
            if (row.getItemName().length() > ITEM_NAME_MAX) {
                row.setItemName(row.getItemName().substring(0, ITEM_NAME_MAX));
            }
            row.setDirection(LedgerDirection.INCOME);
            row.setAmountCents(fee.getAmountCents());
            row.setOrderId(orderId);
            row.setFundId(fee.getId());
            row.setProviderId(serviceUid);
            row.setPayeeId(serviceUid);
            row.setConfirmedBy(serviceUid);
            row.setNote("订单 " + orderNoOf(orderId) + " 服务费结清入账");
            ledgerRepository.saveAndFlush(row);
        }
    }

    /** 款项是否结清（05 §3.6 同口径）：无争议 + 付款方 DECLARED + 收款方 CONFIRMED。 */
    static boolean settled(FundRecord f, List<FundConfirmation> rows) {
        if (Boolean.TRUE.equals(f.getDisputed())) {
            return false;
        }
        boolean declared = rows.stream().anyMatch(r -> r.getUserId().equals(f.getPayerId())
                && r.getState() == FundConfirmState.DECLARED);
        boolean confirmed = rows.stream().anyMatch(r -> r.getUserId().equals(f.getPayeeId())
                && r.getState() == FundConfirmState.CONFIRMED);
        return declared && confirmed;
    }

    // ---------- 内部 ----------

    /** 导出/查询共用的日期窗口（含首不含尾）。 */
    record Window(Instant from, Instant to) {
    }

    static Window window(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "from 与 to（日期）必填");
        }
        if (to.isBefore(from)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "to 不能早于 from");
        }
        java.time.ZoneId zone = java.time.ZoneId.of("Asia/Shanghai");
        return new Window(from.atStartOfDay(zone).toInstant(),
                to.plusDays(1).atStartOfDay(zone).toInstant());
    }

    private LedgerDto.ServiceItem toServiceItem(ServiceRow r) {
        return new LedgerDto.ServiceItem(String.valueOf(r.getId()), r.getItemName(), r.getDirection(),
                r.getAmountCents(), r.getOrderNo(),
                r.getFundId() == null ? null : String.valueOf(r.getFundId()),
                r.getProviderNickname(), r.getPayeeNickname(), r.getConfirmedByNickname(),
                r.getEvidenceFileId() == null ? null : String.valueOf(r.getEvidenceFileId()),
                r.getNote(), fromUtc(r.getCreatedAt()));
    }

    private LedgerDto.ServiceItem toServiceItem(ServiceLedger row, String provider, String payee,
                                                String confirmedBy) {
        return new LedgerDto.ServiceItem(String.valueOf(row.getId()), row.getItemName(),
                row.getDirection().name(), row.getAmountCents(),
                row.getOrderId() == null ? null : orderNoOf(row.getOrderId()),
                row.getFundId() == null ? null : String.valueOf(row.getFundId()),
                provider, payee, confirmedBy,
                row.getEvidenceFileId() == null ? null : String.valueOf(row.getEvidenceFileId()),
                row.getNote(), row.getCreatedAt());
    }

    private String orderNoOf(long orderId) {
        return orderRepository.findById(orderId)
                .map(com.educycle.trade.domain.TradeOrder::getOrderNo)
                .orElse("");
    }

    private String actorNickname(long actorId) {
        return userRepository.findById(actorId).map(AppUser::getNickname).orElse("");
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
