package com.educycle.trade.service;

import com.educycle.catalog.domain.Availability;
import com.educycle.infrastructure.common.ServiceFeeLedgerPort;
import com.educycle.catalog.domain.Item;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.trade.domain.FundConfirmState;
import com.educycle.trade.domain.FundConfirmation;
import com.educycle.trade.domain.FundRecord;
import com.educycle.trade.domain.FundType;
import com.educycle.trade.domain.HandoverConfirmation;
import com.educycle.trade.domain.HandoverKind;
import com.educycle.trade.domain.HandoverRecord;
import com.educycle.trade.domain.HandoverStatus;
import com.educycle.trade.domain.OrderStage;
import com.educycle.trade.domain.OrderType;
import com.educycle.trade.domain.SettlementMethod;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.repository.FundConfirmationRepository;
import com.educycle.trade.repository.FundRecordRepository;
import com.educycle.trade.repository.HandoverConfirmationRepository;
import com.educycle.trade.repository.HandoverRecordRepository;
import com.educycle.trade.repository.TradeOrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 完成条件统一判定（05 §3.7）：交接确认、款项动作、变更接受后调用同一入口；
 * dispute_flag 为真时暂停自动完成。
 */
@Service
public class TradeCompletionService {

    private final TradeOrderRepository orderRepository;
    private final FundRecordRepository fundRepository;
    private final FundConfirmationRepository fundConfirmationRepository;
    private final HandoverRecordRepository handoverRepository;
    private final HandoverConfirmationRepository handoverConfirmationRepository;
    private final ItemRepository itemRepository;
    private final TradeOrderService orderService;
    private final ServiceFeeLedgerPort serviceFeeLedgerPort;

    public TradeCompletionService(TradeOrderRepository orderRepository,
                                  FundRecordRepository fundRepository,
                                  FundConfirmationRepository fundConfirmationRepository,
                                  HandoverRecordRepository handoverRepository,
                                  HandoverConfirmationRepository handoverConfirmationRepository,
                                  ItemRepository itemRepository,
                                  TradeOrderService orderService,
                                  ServiceFeeLedgerPort serviceFeeLedgerPort) {
        this.orderRepository = orderRepository;
        this.fundRepository = fundRepository;
        this.fundConfirmationRepository = fundConfirmationRepository;
        this.handoverRepository = handoverRepository;
        this.handoverConfirmationRepository = handoverConfirmationRepository;
        this.itemRepository = itemRepository;
        this.orderService = orderService;
        this.serviceFeeLedgerPort = serviceFeeLedgerPort;
    }

    /** 阶段推进判定（05 §2 流转表）；调用方须持有订单行锁的同事务内调用。 */
    @Transactional
    public void evaluate(long orderId) {
        TradeOrder order = orderRepository.lockById(orderId).orElse(null);
        if (order == null || order.getStage().terminal()) {
            return;
        }
        if (Boolean.TRUE.equals(order.getDisputeFlag())) {
            return; // 争议暂停自动完成
        }
        switch (order.getStage()) {
            case AWAITING_HANDOVER -> {
                if (order.getOrderType() == OrderType.SALE && handoverConfirmed(order, HandoverKind.SALE)) {
                    order.setStage(OrderStage.AWAITING_SETTLEMENT);
                    order.setHandoverAt(Instant.now());
                    orderRepository.save(order);
                    settleIfReady(order);
                } else if (order.getOrderType() == OrderType.RENTAL
                        && handoverConfirmed(order, HandoverKind.RENT_OUT)
                        && fundsSettled(order, true)) {
                    order.setStage(OrderStage.RENTING);
                    order.setHandoverAt(Instant.now());
                    orderRepository.save(order);
                    itemRepository.findById(order.getItemId()).ifPresent(i -> {
                        i.setAvailability(com.educycle.catalog.domain.Availability.RENTING_OUT);
                        itemRepository.save(i);
                    });
                    orderService.notify(order, order.getBuyerId(), "ORDER_RENTING",
                            "ORDER_RENTING:" + order.getId(), "租期已开始",
                            "「" + title(order) + "」已进入租期，请按约定时间归还。", order.getId());
                }
            }
            case RENTING, AWAITING_RETURN -> {
                if (handoverConfirmed(order, HandoverKind.RETURN)) {
                    order.setStage(OrderStage.AWAITING_SETTLEMENT);
                    order.setReturnedAt(Instant.now());
                    orderRepository.save(order);
                }
                // 转入待结清后继续判定：款项已结清且押金等式成立（如 0 押金）时直接完成
                settleIfReady(order);
            }
            case AWAITING_SETTLEMENT -> settleIfReady(order);
            default -> { }
        }
    }

    /** 待结清状态下的完成判定（款项结清 + 押金等式）。 */
    private void settleIfReady(TradeOrder order) {
        if (order.getStage() != OrderStage.AWAITING_SETTLEMENT) {
            return;
        }
        if (!fundsSettled(order, false)) {
            return;
        }
        if (order.getOrderType() == OrderType.SALE) {
            complete(order, Availability.SOLD);
        } else if (depositEquationHolds(order)) {
            complete(order, returnItemState(order));
        }
    }

    private void complete(TradeOrder order, Availability itemTarget) {
        order.setStage(OrderStage.COMPLETED);
        order.setCompletedAt(Instant.now());
        orderRepository.save(order);
        orderService.releaseOccupancy(order, itemTarget);
        Map<String, Object> details = new HashMap<>();
        details.put("itemAvailability", itemTarget.name());
        // 07 §1：服务费款项结清且平台收款时同事务入账服务收入台账
        serviceFeeLedgerPort.recordServiceFeeOnCompletion(order.getId());
        long eventId = orderService.recordEvent(order, "ORDER_COMPLETED",
                OrderStage.AWAITING_SETTLEMENT.name(), OrderStage.COMPLETED.name(),
                null, null, details);
        orderService.notify(order, order.getBuyerId(), "ORDER_COMPLETED", "ORDER_COMPLETED:" + eventId,
                "订单已完成", "「" + title(order) + "」的订单已完成，欢迎相互评价。", order.getId());
        orderService.notify(order, order.getOwnerId(), "ORDER_COMPLETED_OWNER",
                "ORDER_COMPLETED_OWNER:" + eventId, "订单已完成",
                "「" + title(order) + "」的订单已完成。", order.getId());
    }

    /** 最新修订是否为 CONFIRMED。 */
    public boolean handoverConfirmed(TradeOrder order, HandoverKind kind) {
        return handoverRepository.findLatestByOrderAndKind(order.getId(), kind)
                .map(h -> h.getStatus() == HandoverStatus.CONFIRMED)
                .orElse(false);
    }

    /**
     * 款项是否结清（05 §3.6）：每项无争议 + 付款方 DECLARED + 收款方 CONFIRMED。
     * atHandoverOnly 只查 AT_HANDOVER 款项（租期开始条件）。
     */
    public boolean fundsSettled(TradeOrder order, boolean atHandoverOnly) {
        List<FundRecord> funds = fundRepository.findByOrderIdOrderByCreatedAtAscIdAsc(order.getId());
        if (funds.isEmpty()) {
            return false;
        }
        List<Long> ids = funds.stream().map(FundRecord::getId).toList();
        Map<Long, List<FundConfirmation>> rows = new HashMap<>();
        for (FundConfirmation c : fundConfirmationRepository.findByFundIdIn(ids)) {
            rows.computeIfAbsent(c.getFundId(), k -> new java.util.ArrayList<>()).add(c);
        }
        for (FundRecord f : funds) {
            if (atHandoverOnly && f.getDueContext() != com.educycle.trade.domain.DueContext.AT_HANDOVER) {
                continue;
            }
            if (!settled(f, rows.getOrDefault(f.getId(), List.of()))) {
                return false;
            }
        }
        return true;
    }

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

    /** 押金等式（05 §3.6）：已确认退还 + 已确认抵扣 == 实收押金。 */
    public boolean depositEquationHolds(TradeOrder order) {
        List<FundRecord> funds = fundRepository.findByOrderIdOrderByCreatedAtAscIdAsc(order.getId());
        FundRecord deposit = funds.stream()
                .filter(f -> f.getFundType() == FundType.DEPOSIT)
                .findFirst().orElse(null);
        if (deposit == null || deposit.getAmountCents() == 0) {
            return true;
        }
        List<Long> ids = funds.stream().map(FundRecord::getId).toList();
        Map<Long, List<FundConfirmation>> rows = new HashMap<>();
        for (FundConfirmation c : fundConfirmationRepository.findByFundIdIn(ids)) {
            rows.computeIfAbsent(c.getFundId(), k -> new java.util.ArrayList<>()).add(c);
        }
        long credited = funds.stream()
                .filter(f -> f.getFundType() == FundType.DEPOSIT_RETURN)
                .filter(f -> settled(f, rows.getOrDefault(f.getId(), List.of()))
                        && payeeConfirmed(f, rows.getOrDefault(f.getId(), List.of())))
                .mapToLong(FundRecord::getAmountCents).sum();
        long offset = funds.stream()
                .filter(f -> f.getFundType() == FundType.ADJUSTMENT
                        && f.getSettlement() == SettlementMethod.DEPOSIT_OFFSET
                        && deposit.getId().equals(f.getAgainstFundId()))
                .filter(f -> settled(f, rows.getOrDefault(f.getId(), List.of()))
                        && payeeConfirmed(f, rows.getOrDefault(f.getId(), List.of())))
                .mapToLong(FundRecord::getAmountCents).sum();
        return credited + offset == deposit.getAmountCents();
    }

    private static boolean payeeConfirmed(FundRecord f, List<FundConfirmation> rows) {
        return rows.stream().anyMatch(r -> r.getUserId().equals(f.getPayeeId())
                && r.getState() == FundConfirmState.CONFIRMED);
    }

    /** 归还后商品状态：以已确认 RETURN 交接单的 itemState 为准（物主必填），缺省保持下架。 */
    private Availability returnItemState(TradeOrder order) {
        HandoverRecord returnRecord = handoverRepository
                .findLatestByOrderAndKind(order.getId(), HandoverKind.RETURN)
                .filter(h -> h.getStatus() == HandoverStatus.CONFIRMED)
                .orElse(null);
        if (returnRecord != null && "AVAILABLE".equals(returnRecord.getItemState())) {
            return Availability.AVAILABLE;
        }
        return Availability.OFF_SHELF;
    }

    /** 押金余额上限（05 §3.6）：已确认 + 未确认未撤回 + 本次 ≤ 实收押金。 */
    public long confirmedCredit(long orderId, long newAmount) {
        List<FundRecord> funds = fundRepository.findByOrderIdOrderByCreatedAtAscIdAsc(orderId);
        List<Long> ids = funds.stream().map(FundRecord::getId).toList();
        Map<Long, List<FundConfirmation>> rows = new HashMap<>();
        for (FundConfirmation c : fundConfirmationRepository.findByFundIdIn(ids)) {
            rows.computeIfAbsent(c.getFundId(), k -> new java.util.ArrayList<>()).add(c);
        }
        FundRecord deposit = funds.stream()
                .filter(f -> f.getFundType() == FundType.DEPOSIT)
                .findFirst().orElse(null);
        long total = funds.stream()
                .filter(f -> f.getFundType() == FundType.DEPOSIT_RETURN
                        || (f.getFundType() == FundType.ADJUSTMENT
                                && f.getSettlement() == SettlementMethod.DEPOSIT_OFFSET
                                && deposit != null && deposit.getId().equals(f.getAgainstFundId())))
                .mapToLong(FundRecord::getAmountCents).sum() + newAmount;
        return deposit == null ? total : deposit.getAmountCents() - total;
    }

    private static String title(TradeOrder order) {
        Object t = order.getSnapshot().get("item") instanceof Map<?, ?> m ? m.get("title") : null;
        return t == null ? "订单" : t.toString();
    }
}
