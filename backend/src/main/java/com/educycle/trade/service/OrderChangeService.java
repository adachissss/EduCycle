package com.educycle.trade.service;

import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.trade.domain.ChangeStatus;
import com.educycle.trade.domain.ChangeType;
import com.educycle.trade.domain.DueContext;
import com.educycle.trade.domain.FundRecord;
import com.educycle.trade.domain.FundType;
import com.educycle.trade.domain.HandoverStatus;
import com.educycle.trade.domain.OrderChange;
import com.educycle.trade.domain.OrderStage;
import com.educycle.trade.domain.SettlementMethod;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.repository.FundConfirmationRepository;
import com.educycle.trade.repository.FundRecordRepository;
import com.educycle.trade.repository.HandoverRecordRepository;
import com.educycle.trade.repository.OrderChangeRepository;
import com.educycle.trade.repository.TradeOrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 预约变更（05 §3.4）：双方确认制；同一类型至多一条 PENDING。 */
@Service
public class OrderChangeService {

    private final OrderChangeRepository changeRepository;
    private final TradeOrderRepository orderRepository;
    private final FundRecordRepository fundRepository;
    private final FundConfirmationRepository fundConfirmationRepository;
    private final HandoverRecordRepository handoverRepository;
    private final TradeOrderService orderService;
    private final TradeCompletionService completionService;

    public OrderChangeService(OrderChangeRepository changeRepository,
                              TradeOrderRepository orderRepository,
                              FundRecordRepository fundRepository,
                              FundConfirmationRepository fundConfirmationRepository,
                              HandoverRecordRepository handoverRepository,
                              TradeOrderService orderService,
                              TradeCompletionService completionService) {
        this.changeRepository = changeRepository;
        this.orderRepository = orderRepository;
        this.fundRepository = fundRepository;
        this.fundConfirmationRepository = fundConfirmationRepository;
        this.handoverRepository = handoverRepository;
        this.orderService = orderService;
        this.completionService = completionService;
    }

    /** 发起变更：阶段约束 + 同类型唯一 PENDING。 */
    @Transactional
    public void propose(long actorId, long orderId, String changeType, Map<String, Object> proposal) {
        ChangeType type = parseType(changeType);
        TradeOrder order = orderService.requireTrader(orderId, actorId, true);
        if (order.getStage().terminal()) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "订单已结束，不能变更");
        }
        requireStageForType(order, type);
        if (changeRepository.findFirstByOrderIdAndChangeTypeAndStatus(orderId, type, ChangeStatus.PENDING).isPresent()) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "已存在未处理的同类变更");
        }
        Map<String, Object> p = proposal == null ? new HashMap<>() : proposal;
        validateProposal(type, order, p);
        OrderChange change = new OrderChange();
        change.setOrderId(orderId);
        change.setChangeType(type);
        change.setProposal(p);
        change.setProposedBy(actorId);
        change.setStatus(ChangeStatus.PENDING);
        changeRepository.save(change);
        long eventId = orderService.recordEvent(order, "CHANGE_PROPOSED", null, null, actorId,
                type.name(), Map.of("changeId", change.getId()));
        orderService.notify(order, other(order, actorId), "CHANGE_PROPOSED", "CHANGE_PROPOSED:" + eventId,
                "收到变更请求", "「" + title(order) + "」收到" + typeName(type) + "请求，请处理。", order.getId());
    }

    /** 对方接受：重查阶段约束后生效。 */
    @Transactional
    public void accept(long actorId, long changeId) {
        // 行锁串行化并发处理；锁后状态检查才安全
        OrderChange change = changeRepository.lockById(changeId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "变更不存在"));
        if (change.getStatus() != ChangeStatus.PENDING) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "变更已处理");
        }
        TradeOrder order = orderService.requireTrader(change.getOrderId(), actorId, true);
        if (change.getProposedBy().equals(actorId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅对方可接受变更");
        }
        if (order.getStage().terminal()) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "订单已结束，不能接受变更");
        }
        requireStageForType(order, change.getChangeType());
        Map<String, Object> p = change.getProposal();
        switch (change.getChangeType()) {
            case CANCEL -> {
                requireCancellable(order);
                orderService.cancel(order, order.getStage().name(), OrderStage.CANCELLED.name(),
                        "对方同意取消", actorId, "CHANGE_ACCEPTED", Map.of("changeId", changeId));
            }
            case RESCHEDULE -> {
                order.setMeetingPlaceId(asLong(p.get("meetingPlaceId")));
                order.setMeetingTime(asInstant(p.get("meetingTime")));
                orderRepository.save(order);
            }
            case RETURN_SCHEDULE -> {
                order.setReturnDueDate(asLocalDate(p.get("returnDate")));
                order.setReturnMeetingPlaceId(asLong(p.get("returnMeetingPlaceId")));
                order.setReturnMeetingTime(asInstant(p.get("returnMeetingTime")));
                if (order.getStage() == OrderStage.RENTING) {
                    order.setStage(OrderStage.AWAITING_RETURN);
                }
                orderRepository.save(order);
            }
            case AMOUNT_ADJUST -> {
                p.put("__changeId", changeId);
                long fundId = applyAmountAdjust(order, p);
                Map<String, Object> details = new HashMap<>(Map.of("changeId", changeId));
                details.put("fundId", fundId);
                orderService.recordEvent(order, "FUND_ADJUSTED", null, null, actorId,
                        String.valueOf(p.get("note")), details);
                completionService.evaluate(order.getId());
            }
        }
        change.setStatus(ChangeStatus.ACCEPTED);
        change.setRespondedBy(actorId);
        change.setRespondedAt(Instant.now());
        changeRepository.save(change);
        if (change.getChangeType() != ChangeType.CANCEL) {
            // CANCEL 已在 cancel() 内记录 CHANGE_ACCEPTED 事件
            orderService.recordEvent(order, "CHANGE_ACCEPTED", order.getStage().name(),
                    order.getStage().name(), actorId, null, Map.of("changeId", changeId));
        }
        orderService.notify(order, change.getProposedBy(), "CHANGE_ACCEPTED",
                "CHANGE_ACCEPTED:" + changeId, "变更已被接受",
                "「" + title(order) + "」的" + typeName(change.getChangeType()) + "已被接受。", order.getId());
    }

    @Transactional
    public void reject(long actorId, long changeId, String reason) {
        // 行锁串行化并发处理；锁后状态检查才安全
        OrderChange change = changeRepository.lockById(changeId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "变更不存在"));
        if (change.getStatus() != ChangeStatus.PENDING) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "变更已处理");
        }
        TradeOrder order = orderService.requireTrader(change.getOrderId(), actorId, true);
        if (change.getProposedBy().equals(actorId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅对方可拒绝变更");
        }
        change.setStatus(ChangeStatus.REJECTED);
        change.setResponseNote(reason);
        change.setRespondedBy(actorId);
        change.setRespondedAt(Instant.now());
        changeRepository.save(change);
        long eventId = orderService.recordEvent(order, "CHANGE_REJECTED", null, null, actorId,
                reason, Map.of("changeId", changeId));
        orderService.notify(order, change.getProposedBy(), "CHANGE_REJECTED",
                "CHANGE_REJECTED:" + eventId, "变更被拒绝",
                "「" + title(order) + "」的" + typeName(change.getChangeType()) + "被拒绝。", order.getId());
    }

    @Transactional
    public void withdraw(long actorId, long changeId) {
        // 行锁串行化并发处理；锁后状态检查才安全
        OrderChange change = changeRepository.lockById(changeId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "变更不存在"));
        if (change.getStatus() != ChangeStatus.PENDING) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "变更已处理");
        }
        TradeOrder order = orderService.requireTrader(change.getOrderId(), actorId, true);
        if (!change.getProposedBy().equals(actorId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅发起方可撤回变更");
        }
        change.setStatus(ChangeStatus.WITHDRAWN);
        change.setRespondedBy(actorId);
        change.setRespondedAt(Instant.now());
        changeRepository.save(change);
        long eventId = orderService.recordEvent(order, "CHANGE_WITHDRAWN", null, null, actorId,
                null, Map.of("changeId", changeId));
        orderService.notify(order, other(order, actorId), "CHANGE_WITHDRAWN",
                "CHANGE_WITHDRAWN:" + eventId, "变更已撤回",
                "「" + title(order) + "」的" + typeName(change.getChangeType()) + "已被撤回。", order.getId());
    }

    // ---------- 内部 ----------

    /** 提案结构校验（05 §3.4）：按类型校验字段，避免非法值在 accept 时 500。 */
    private void validateProposal(ChangeType type, TradeOrder order, Map<String, Object> p) {
        switch (type) {
            case CANCEL -> {}
            case RESCHEDULE -> {
                Long placeId = asLong(p.get("meetingPlaceId"));
                orderService.requireMeetingPlace(placeId);
                Instant t = parseInstant(p.get("meetingTime"), "meetingTime");
                if (!t.isAfter(Instant.now())) {
                    throw new BizException(ErrorCode.VALIDATION_ERROR, "新约时间须晚于当前时间");
                }
            }
            case RETURN_SCHEDULE -> {
                LocalDate date = parseLocalDate(p.get("returnDate"), "returnDate");
                LocalDate start = order.getStartDate();
                if (start != null && date.isBefore(start)) {
                    throw new BizException(ErrorCode.VALIDATION_ERROR, "归还日不能早于起租日");
                }
                Long placeId = asLong(p.get("returnMeetingPlaceId"));
                if (placeId != null) {
                    orderService.requireMeetingPlace(placeId);
                }
                Object t = p.get("returnMeetingTime");
                if (t != null) {
                    parseInstant(t, "returnMeetingTime");
                }
            }
            case AMOUNT_ADJUST -> {
                FundType ft;
                try {
                    ft = FundType.valueOf(p.get("fundType") == null ? "" : String.valueOf(p.get("fundType")));
                } catch (Exception e) {
                    throw new BizException(ErrorCode.VALIDATION_ERROR, "fundType 不合法");
                }
                if (ft != FundType.DEPOSIT_RETURN && ft != FundType.ADJUSTMENT) {
                    throw new BizException(ErrorCode.VALIDATION_ERROR, "调整仅限押金退还或金额调整");
                }
                if (asLong(p.get("amountCents")) == null) {
                    throw new BizException(ErrorCode.VALIDATION_ERROR, "金额必填");
                }
                Long payerId = asLong(p.get("payerId"));
                Long payeeId = asLong(p.get("payeeId"));
                if (payerId == null || payeeId == null || payerId.equals(payeeId)
                        || !order.isParticipant(payerId) || !order.isParticipant(payeeId)) {
                    throw new BizException(ErrorCode.VALIDATION_ERROR, "收付款方须为订单双方");
                }
                if (ft == FundType.DEPOSIT_RETURN && !order.getOwnerId().equals(payerId)) {
                    throw new BizException(ErrorCode.VALIDATION_ERROR, "押金退还须由物主发起");
                }
            }
        }
    }

    private static Instant parseInstant(Object o, String field) {
        if (o == null) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 必填");
        }
        try {
            return Instant.parse(String.valueOf(o));
        } catch (Exception e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 格式非法");
        }
    }

    private static LocalDate parseLocalDate(Object o, String field) {
        if (o == null) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 必填");
        }
        try {
            return LocalDate.parse(String.valueOf(o));
        } catch (Exception e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 格式非法");
        }
    }

    void requireStageForType(TradeOrder order, ChangeType type) {
        switch (type) {
            case CANCEL -> {
                if (order.getStage() != OrderStage.AWAITING_HANDOVER
                        && order.getStage() != OrderStage.RENTING
                        && order.getStage() != OrderStage.AWAITING_RETURN) {
                    throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "当前阶段不能取消");
                }
            }
            case RESCHEDULE -> requireStage(order, OrderStage.AWAITING_HANDOVER, "仅待交接阶段可改约");
            case RETURN_SCHEDULE -> {
                if (order.getStage() != OrderStage.RENTING && order.getStage() != OrderStage.AWAITING_RETURN) {
                    throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "仅租期/待归还阶段可约归还");
                }
            }
            case AMOUNT_ADJUST -> {
                if (order.getStage() == OrderStage.PENDING_RESPONSE) {
                    throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "订单接受后才能调整金额");
                }
            }
        }
    }

    /** 取消前置（05 §3.4）：无已确认交接、无任何款项声明/确认行、无未决争议。 */
    private void requireCancellable(TradeOrder order) {
        if (handoverRepository.findLatestPerKind(order.getId()).stream()
                .anyMatch(h -> h.getStatus() == HandoverStatus.CONFIRMED)) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "已确认交接的订单不能取消");
        }
        List<Long> fundIds = fundRepository.findByOrderIdOrderByCreatedAtAscIdAsc(order.getId()).stream()
                .map(FundRecord::getId).toList();
        boolean anyConfirmation = !fundIds.isEmpty()
                && !fundConfirmationRepository.findByFundIdIn(fundIds).isEmpty();
        if (anyConfirmation) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "已有款项声明/确认的订单不能取消");
        }
        if (Boolean.TRUE.equals(order.getDisputeFlag())) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "存在未决争议的订单不能取消");
        }
    }

    /** 生成调整款项（05 §3.4 AMOUNT_ADJUST）；返回新款项 id。 */
    private long applyAmountAdjust(TradeOrder order, Map<String, Object> p) {
        FundType type;
        try {
            type = FundType.valueOf(String.valueOf(p.get("fundType")));
        } catch (Exception e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "fundType 不合法");
        }
        if (type != FundType.DEPOSIT_RETURN && type != FundType.ADJUSTMENT) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "调整仅限押金退还或金额调整");
        }
        if (type == FundType.DEPOSIT_RETURN && !order.getOwnerId().equals(asLong(p.get("payerId")))) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "押金退还须由物主发起");
        }
        Long amountBoxed = asLong(p.get("amountCents"));
        long amount = amountBoxed == null ? -1 : amountBoxed;
        if (amount <= 0) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "金额须为正数");
        }
        Long payerId = asLong(p.get("payerId"));
        Long payeeId = asLong(p.get("payeeId"));
        if (!order.isParticipant(payerId) || !order.isParticipant(payeeId)
                || payerId.equals(payeeId)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "收付款方须为订单双方");
        }
        SettlementMethod settlement;
        try {
            settlement = SettlementMethod.valueOf(String.valueOf(p.getOrDefault("settlement", "OFFLINE")));
        } catch (Exception e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "settlement 不合法");
        }
        Long againstFundId = p.get("againstFundId") == null ? null : asLong(p.get("againstFundId"));
        if (settlement == SettlementMethod.DEPOSIT_OFFSET) {
            if (type != FundType.ADJUSTMENT || againstFundId == null
                    || !fundRepository.findById(againstFundId)
                            .map(f -> f.getOrderId().equals(order.getId()) && f.getFundType() == FundType.DEPOSIT)
                            .orElse(false)) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "押金抵扣须指向本订单押金款项");
            }
        }
        FundRecord fund = orderService.saveFund(order.getId(), type, payerId, payeeId, amount,
                settlement, type == FundType.DEPOSIT_RETURN ? DueContext.AT_RETURN : DueContext.AT_HANDOVER,
                String.valueOf(p.getOrDefault("note", "")));
        fund.setCreatedBy(payerId);
        fund.setSourceChangeId(asLong(p.get("__changeId")));
        fundRepository.save(fund);
        if (completionService.confirmedCredit(order.getId(), 0) < 0
                && (type == FundType.DEPOSIT_RETURN || settlement == SettlementMethod.DEPOSIT_OFFSET)) {
            throw new BizException(ErrorCode.FUND_SETTLEMENT_IMBALANCED, "押金结算超额");
        }
        return fund.getId();
    }

    static ChangeType parseType(String s) {
        try {
            return ChangeType.valueOf(s == null ? "" : s.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR,
                    "changeType 取值应为 CANCEL/RESCHEDULE/RETURN_SCHEDULE/AMOUNT_ADJUST");
        }
    }

    private static void requireStage(TradeOrder order, OrderStage stage, String msg) {
        if (order.getStage() != stage) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, msg);
        }
    }

    private static long other(TradeOrder order, long userId) {
        return order.getBuyerId().equals(userId) ? order.getOwnerId() : order.getBuyerId();
    }

    private static String title(TradeOrder order) {
        Object t = order.getSnapshot().get("item") instanceof Map<?, ?> m ? m.get("title") : null;
        return t == null ? "订单" : t.toString();
    }

    private static String typeName(ChangeType type) {
        return switch (type) {
            case CANCEL -> "取消";
            case RESCHEDULE -> "改约";
            case RETURN_SCHEDULE -> "归还安排";
            case AMOUNT_ADJUST -> "金额调整";
        };
    }

    private static Long asLong(Object o) {
        if (o == null) {
            return null;
        }
        if (o instanceof Number n) {
            return n.longValue();
        }
        return Long.parseLong(String.valueOf(o));
    }

    private static Instant asInstant(Object o) {
        return o == null ? null : Instant.parse(String.valueOf(o));
    }

    private static LocalDate asLocalDate(Object o) {
        return o == null ? null : LocalDate.parse(String.valueOf(o));
    }
}
