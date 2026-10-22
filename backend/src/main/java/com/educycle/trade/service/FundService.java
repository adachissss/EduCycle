package com.educycle.trade.service;

import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.trade.domain.DueContext;
import com.educycle.trade.domain.FundConfirmState;
import com.educycle.trade.domain.FundConfirmation;
import com.educycle.trade.domain.FundRecord;
import com.educycle.trade.domain.FundType;
import com.educycle.trade.domain.OrderStage;
import com.educycle.trade.domain.SettlementMethod;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.dto.FundDto;
import com.educycle.trade.repository.FundConfirmationRepository;
import com.educycle.trade.repository.FundRecordRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 款项（05 §3.6）：平台不托管资金。已结清 = 付款方 DECLARED + 收款方 CONFIRMED + 无争议。
 * 核心款项由系统按快照创建且不可修改，调整一律新增款项。
 */
@Service
public class FundService {

    private final FundRecordRepository fundRepository;
    private final FundConfirmationRepository confirmationRepository;
    private final TradeOrderService orderService;
    private final TradeCompletionService completionService;
    private final com.educycle.governance.service.CaseService caseService;

    public FundService(FundRecordRepository fundRepository,
                       FundConfirmationRepository confirmationRepository,
                       TradeOrderService orderService,
                       TradeCompletionService completionService,
                       com.educycle.governance.service.CaseService caseService) {
        this.fundRepository = fundRepository;
        this.confirmationRepository = confirmationRepository;
        this.orderService = orderService;
        this.completionService = completionService;
        this.caseService = caseService;
    }

    /** 款项列表：仅参与者。 */
    @Transactional(readOnly = true)
    public List<FundDto.Item> list(long viewerId, long orderId) {
        TradeOrder order = orderService.requireParticipant(orderId, viewerId, false);
        List<FundRecord> funds = fundRepository.findByOrderIdOrderByCreatedAtAscIdAsc(orderId);
        List<Long> ids = funds.stream().map(FundRecord::getId).toList();
        Map<Long, List<FundConfirmation>> rows = new HashMap<>();
        if (!ids.isEmpty()) {
            for (FundConfirmation c : confirmationRepository.findByFundIdIn(ids)) {
                rows.computeIfAbsent(c.getFundId(), k -> new java.util.ArrayList<>()).add(c);
            }
        }
        return funds.stream().map(f -> {
            List<FundConfirmation> rs = rows.getOrDefault(f.getId(), List.of());
            return new FundDto.Item(
                    String.valueOf(f.getId()), f.getFundType().name(), f.getAmountCents(),
                    String.valueOf(f.getPayerId()), String.valueOf(f.getPayeeId()),
                    f.getSettlement().name(), f.getDueContext().name(),
                    f.getAgainstFundId() == null ? null : String.valueOf(f.getAgainstFundId()),
                    f.getNote(), f.getDisputed(),
                    rs.stream().anyMatch(r -> r.getUserId().equals(f.getPayerId())
                            && r.getState() == FundConfirmState.DECLARED),
                    rs.stream().anyMatch(r -> r.getUserId().equals(f.getPayeeId())
                            && r.getState() == FundConfirmState.CONFIRMED),
                    f.getCreatedAt());
        }).toList();
    }

    /** 新增协商款项（05 §3.6）。 */
    @Transactional
    public FundDto.Item add(long actorId, long orderId, FundDto.AddRequest req) {
        TradeOrder order = orderService.requireTrader(orderId, actorId, true);
        if (order.getStage().terminal()) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "订单已结束，不能新增款项");
        }
        FundType type;
        try {
            type = FundType.valueOf(req.fundType() == null ? "" : req.fundType().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "fundType 不合法");
        }
        if (type == FundType.SERVICE_FEE || type == FundType.SALE_PAYMENT
                || type == FundType.RENT || type == FundType.DEPOSIT) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "核心款项由系统创建，不能新增");
        }
        if (req.amountCents() == null || req.amountCents() <= 0) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "金额须为正数");
        }
        Long payerId = parseId(req.payerId(), "payerId");
        Long payeeId = parseId(req.payeeId(), "payeeId");
        if (!order.isParticipant(payerId) || !order.isParticipant(payeeId) || payerId.equals(payeeId)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "收付款方须为订单双方");
        }
        if (type == FundType.DEPOSIT_RETURN && !order.getOwnerId().equals(payerId)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "押金退还只能由物主发起");
        }
        if (type == FundType.ADJUSTMENT && !payerId.equals(actorId)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "金额调整由付款方自行创建");
        }
        SettlementMethod settlement;
        try {
            settlement = SettlementMethod.valueOf(
                    req.settlement() == null ? "OFFLINE" : req.settlement().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "settlement 不合法");
        }
        Long againstFundId = req.againstFundId() == null ? null : parseId(req.againstFundId(), "againstFundId");
        if (settlement == SettlementMethod.DEPOSIT_OFFSET) {
            if (type != FundType.ADJUSTMENT || againstFundId == null
                    || !fundRepository.findById(againstFundId)
                            .map(f -> f.getOrderId().equals(orderId) && f.getFundType() == FundType.DEPOSIT)
                            .orElse(false)) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "押金抵扣须指向本订单押金款项");
            }
        }
        FundRecord fund = orderService.saveFund(orderId, type, payerId, payeeId, req.amountCents(),
                settlement, type == FundType.DEPOSIT_RETURN ? DueContext.AT_RETURN : DueContext.AT_HANDOVER,
                req.note() == null ? "" : req.note());
        fund.setCreatedBy(actorId);
        fundRepository.save(fund);
        if ((type == FundType.DEPOSIT_RETURN || settlement == SettlementMethod.DEPOSIT_OFFSET)
                && completionService.confirmedCredit(orderId, 0) < 0) {
            throw new BizException(ErrorCode.FUND_SETTLEMENT_IMBALANCED, "押金结算超额");
        }
        long eventId = orderService.recordEvent(order, "FUND_ADDED", null, null, actorId, null,
                Map.of("fundId", fund.getId(), "fundType", type.name()));
        orderService.notify(order, other(order, actorId), "FUND_ADDED", "FUND_ADDED:" + eventId,
                "新增款项", "「" + title(order) + "」新增了" + typeName(type) + " " + fen(req.amountCents()) + " 元。",
                orderId);
        return toItem(fund);
    }

    /** 付款方声明已付。 */
    @Transactional
    public void declare(long actorId, long fundId, String note) {
        FundRecord fund = requireFund(fundId);
        TradeOrder order = orderService.requireFundAccess(fund.getOrderId(), actorId, true,
                fund.getPayerId(), fund.getPayeeId());
        if (order.getStage().terminal()) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "订单已结束，款项不可操作");
        }
        if (!fund.getPayerId().equals(actorId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅付款方可声明");
        }
        if (Boolean.TRUE.equals(fund.getDisputed())) {
            throw new BizException(ErrorCode.FUND_STATE_CONFLICT, "款项存在异议，需先解决争议");
        }
        upsert(fundId, actorId, FundConfirmState.DECLARED, note);
        long eventId = orderService.recordEvent(order, "FUND_DECLARED", null, null, actorId, note,
                Map.of("fundId", fundId));
        orderService.notify(order, fund.getPayeeId(), "FUND_DECLARED", "FUND_DECLARED:" + eventId,
                "款项已声明支付", "「" + title(order) + "」的" + typeName(fund.getFundType())
                        + " " + fen(fund.getAmountCents()) + " 元已声明支付，请确认后核销。", fund.getOrderId());
        completionService.evaluate(fund.getOrderId());
    }

    /** 收款方确认到账。 */
    @Transactional
    public void confirm(long actorId, long fundId, String note) {
        FundRecord fund = requireFund(fundId);
        TradeOrder order = orderService.requireFundAccess(fund.getOrderId(), actorId, true,
                fund.getPayerId(), fund.getPayeeId());
        if (order.getStage().terminal()) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "订单已结束，款项不可操作");
        }
        if (!fund.getPayeeId().equals(actorId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅收款方可确认");
        }
        if (Boolean.TRUE.equals(fund.getDisputed())) {
            throw new BizException(ErrorCode.FUND_STATE_CONFLICT, "款项存在异议，需先解决争议");
        }
        upsert(fundId, actorId, FundConfirmState.CONFIRMED, note);
        long eventId = orderService.recordEvent(order, "FUND_CONFIRMED", null, null, actorId, note,
                Map.of("fundId", fundId));
        orderService.notify(order, fund.getPayerId(), "FUND_CONFIRMED", "FUND_CONFIRMED:" + eventId,
                "款项已确认到账", "「" + title(order) + "」的" + typeName(fund.getFundType())
                        + " " + fen(fund.getAmountCents()) + " 元已确认到账。", fund.getOrderId());
        completionService.evaluate(fund.getOrderId());
    }

    /** 发起异议：清空双方确认行 + 订单争议标记（暂停自动完成）。 */
    @Transactional
    public void dispute(long actorId, long fundId, String note) {
        FundRecord fund = requireFund(fundId);
        TradeOrder order = orderService.requireFundAccess(fund.getOrderId(), actorId, true,
                fund.getPayerId(), fund.getPayeeId());
        if (order.getStage().terminal()) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "订单已结束，款项不可操作");
        }
        if (Boolean.TRUE.equals(fund.getDisputed())) {
            throw new BizException(ErrorCode.FUND_STATE_CONFLICT, "款项已存在异议");
        }
        fund.setDisputed(true);
        fundRepository.save(fund);
        confirmationRepository.deleteAllByFundId(fundId);
        if (!Boolean.TRUE.equals(order.getDisputeFlag())) {
            order.setDisputeFlag(true);
            orderRepositorySave(order);
        }
        long eventId = orderService.recordEvent(order, "FUND_DISPUTED", null, null, actorId, note,
                Map.of("fundId", fundId));
        orderService.notify(order, fund.getPayerId(), "FUND_DISPUTED_P", "FUND_DISPUTED_P:" + eventId,
                "款项争议", "「" + title(order) + "」的" + typeName(fund.getFundType())
                        + "存在争议，自动结算已暂停。", fund.getOrderId());
        orderService.notify(order, fund.getPayeeId(), "FUND_DISPUTED_R", "FUND_DISPUTED_R:" + eventId,
                "款项争议", "「" + title(order) + "」的" + typeName(fund.getFundType())
                        + "存在争议，自动结算已暂停。", fund.getOrderId());
    }

    /** 解决异议：款项恢复 + 无其他争议时清除订单标记。 */
    @Transactional
    public void resolve(long actorId, long fundId, String note) {
        FundRecord fund = requireFund(fundId);
        TradeOrder order = orderService.requireFundAccess(fund.getOrderId(), actorId, true,
                fund.getPayerId(), fund.getPayeeId());
        if (order.getStage().terminal()) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "订单已结束，款项不可操作");
        }
        if (!Boolean.TRUE.equals(fund.getDisputed())) {
            throw new BizException(ErrorCode.FUND_STATE_CONFLICT, "款项不存在异议");
        }
        fund.setDisputed(false);
        fundRepository.save(fund);
        caseService.recomputeOrderDisputeFlag(order);
        long eventId = orderService.recordEvent(order, "FUND_RESOLVED", null, null, actorId, note,
                Map.of("fundId", fundId));
        orderService.notify(order, other(order, actorId), "FUND_RESOLVED", "FUND_RESOLVED:" + eventId,
                "争议已解决", "「" + title(order) + "」的款项争议已解决，自动结算恢复。", fund.getOrderId());
        completionService.evaluate(fund.getOrderId());
    }

    /** 撤回协商款项：仅限本人创建、未确认、类型为调整/退押。 */
    @Transactional
    public void withdraw(long actorId, long fundId) {
        FundRecord fund = requireFund(fundId);
        TradeOrder order = orderService.requireFundAccess(fund.getOrderId(), actorId, true,
                fund.getPayerId(), fund.getPayeeId());
        if (order.getStage().terminal()) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "订单已结束，款项不可操作");
        }
        if (fund.getFundType() != FundType.ADJUSTMENT && fund.getFundType() != FundType.DEPOSIT_RETURN) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "核心款项不能撤回");
        }
        if (fund.getSourceChangeId() != null) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "变更生成的款项不能撤回");
        }
        if (fund.getCreatedBy() == null || !fund.getCreatedBy().equals(actorId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅创建者可撤回");
        }
        if (!confirmationRepository.findByFundId(fundId).isEmpty()) {
            throw new BizException(ErrorCode.FUND_STATE_CONFLICT, "已有确认的款项不能撤回");
        }
        confirmationRepository.deleteAllByFundId(fundId);
        fundRepository.delete(fund);
        long eventId = orderService.recordEvent(order, "FUND_WITHDRAWN", null, null, actorId, null,
                Map.of("fundId", fundId, "fundType", fund.getFundType().name()));
        orderService.notify(order, other(order, actorId), "FUND_WITHDRAWN", "FUND_WITHDRAWN:" + eventId,
                "款项已撤回", "「" + title(order) + "」的" + typeName(fund.getFundType()) + "已被撤回。",
                fund.getOrderId());
        completionService.evaluate(fund.getOrderId());
    }

    // ---------- 内部 ----------

    private FundDto.Item toItem(FundRecord f) {
        return new FundDto.Item(String.valueOf(f.getId()), f.getFundType().name(), f.getAmountCents(),
                String.valueOf(f.getPayerId()), String.valueOf(f.getPayeeId()), f.getSettlement().name(),
                f.getDueContext().name(), f.getAgainstFundId() == null ? null : String.valueOf(f.getAgainstFundId()),
                f.getNote(), f.getDisputed(), false, false, f.getCreatedAt());
    }

    private void upsert(long fundId, long userId, FundConfirmState state, String note) {
        FundConfirmation row = confirmationRepository.findByFundIdAndUserId(fundId, userId)
                .orElseGet(() -> {
                    FundConfirmation c = new FundConfirmation();
                    c.setFundId(fundId);
                    c.setUserId(userId);
                    return c;
                });
        row.setState(state);
        row.setNote(note == null ? "" : note);
        confirmationRepository.save(row);
    }

    private FundRecord requireFund(long fundId) {
        return fundRepository.findById(fundId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "款项不存在"));
    }

    private void orderRepositorySave(TradeOrder order) {
        orderService.saveOrder(order);
    }

    private static long other(TradeOrder order, long userId) {
        return order.getBuyerId().equals(userId) ? order.getOwnerId() : order.getBuyerId();
    }

    private static String title(TradeOrder order) {
        Object t = order.getSnapshot().get("item") instanceof Map<?, ?> m ? m.get("title") : null;
        return t == null ? "订单" : t.toString();
    }

    private static String fen(Long cents) {
        return String.format(java.util.Locale.ROOT, "%.2f", cents / 100.0);
    }

    private static String typeName(FundType type) {
        return switch (type) {
            case SALE_PAYMENT -> "货款";
            case RENT -> "租金";
            case DEPOSIT -> "押金";
            case DEPOSIT_RETURN -> "押金退还";
            case SERVICE_FEE -> "服务费";
            case ADJUSTMENT -> "金额调整";
        };
    }

    private static Long parseId(String s, String field) {
        if (s == null || s.isBlank()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 必填");
        }
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 非法");
        }
    }
}
