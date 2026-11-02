package com.educycle.trade.service;

import com.educycle.catalog.domain.Availability;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.infrastructure.common.DemandCompletionPort;
import com.educycle.messaging.service.ConversationService;
import com.educycle.trade.domain.HandoverKind;
import com.educycle.trade.domain.HandoverRecord;
import com.educycle.trade.domain.HandoverStatus;
import com.educycle.trade.domain.OrderStage;
import com.educycle.trade.domain.OrderType;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.repository.HandoverRecordRepository;
import com.educycle.trade.repository.TradeOrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 完成条件统一判定（05 §2）：状态推进依据交接双方确认，不依赖逐笔款项记录；
 * dispute_flag 为真时暂停自动完成。
 * 出售交接双方确认 → 完成（已售出）；租赁租出双方确认 → 租用中；
 * 租赁归还双方确认（含押金处理声明）→ 完成（恢复可租或下架）。
 * 来源求租的订单完成时联动需求结束（08 §4.3）。
 */
@Service
public class TradeCompletionService {

    /** 终态阶段：求租成交后不再取消。 */
    private static final List<OrderStage> TERMINAL_STAGES = List.of(
            OrderStage.COMPLETED, OrderStage.CANCELLED, OrderStage.ABNORMAL_CLOSED);

    private final TradeOrderRepository orderRepository;
    private final HandoverRecordRepository handoverRepository;
    private final ItemRepository itemRepository;
    private final TradeOrderService orderService;
    private final DemandCompletionPort demandCompletionPort;
    private final ConversationService conversationService;

    public TradeCompletionService(TradeOrderRepository orderRepository,
                                  HandoverRecordRepository handoverRepository,
                                  ItemRepository itemRepository,
                                  TradeOrderService orderService,
                                  DemandCompletionPort demandCompletionPort,
                                  ConversationService conversationService) {
        this.orderRepository = orderRepository;
        this.handoverRepository = handoverRepository;
        this.itemRepository = itemRepository;
        this.orderService = orderService;
        this.demandCompletionPort = demandCompletionPort;
        this.conversationService = conversationService;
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
                    order.setHandoverAt(Instant.now());
                    complete(order, OrderStage.AWAITING_HANDOVER, Availability.SOLD);
                } else if (order.getOrderType() == OrderType.RENTAL
                        && handoverConfirmed(order, HandoverKind.RENT_OUT)) {
                    order.setStage(OrderStage.RENTING);
                    order.setHandoverAt(Instant.now());
                    orderRepository.save(order);
                    itemRepository.findById(order.getItemId()).ifPresent(i -> {
                        i.setAvailability(Availability.RENTING_OUT);
                        itemRepository.save(i);
                    });
                    orderService.notify(order, order.getBuyerId(), "ORDER_RENTING",
                            "ORDER_RENTING:" + order.getId(), "租期已开始",
                            "「" + title(order) + "」已进入租期，请按约定时间归还。", order.getId());
                }
            }
            case RENTING -> {
                if (handoverConfirmed(order, HandoverKind.RETURN)) {
                    order.setReturnedAt(Instant.now());
                    complete(order, OrderStage.RENTING, returnItemState(order));
                } else if (returnSubmitted(order)) {
                    order.setStage(OrderStage.AWAITING_RETURN);
                    orderRepository.save(order);
                }
            }
            case AWAITING_RETURN -> {
                if (handoverConfirmed(order, HandoverKind.RETURN)) {
                    order.setReturnedAt(Instant.now());
                    complete(order, OrderStage.AWAITING_RETURN, returnItemState(order));
                }
            }
            default -> { }
        }
    }

    /** 完成：释放本订单占用 + 商品置目标状态 + 事件 + 通知。 */
    private void complete(TradeOrder order, OrderStage fromStage, Availability itemTarget) {
        order.setStage(OrderStage.COMPLETED);
        order.setCompletedAt(Instant.now());
        orderRepository.save(order);
        orderService.releaseOccupancy(order, itemTarget);
        Map<String, Object> details = new HashMap<>();
        details.put("itemAvailability", itemTarget.name());
        long eventId = orderService.recordEvent(order, "ORDER_COMPLETED",
                fromStage.name(), OrderStage.COMPLETED.name(), null, null, details);
        orderService.notify(order, order.getBuyerId(), "ORDER_COMPLETED", "ORDER_COMPLETED:" + eventId,
                "交易已完成", "「" + title(order) + "」的交易已完成，欢迎相互评价。", order.getId());
        orderService.notify(order, order.getOwnerId(), "ORDER_COMPLETED_OWNER",
                "ORDER_COMPLETED_OWNER:" + eventId, "交易已完成",
                "「" + title(order) + "」的交易已完成。", order.getId());
        resolveDemand(order);
    }

    /**
     * 来源求租联动（08 §4.3）：需求置 RESOLVED、成交联系记录回填订单、其他物主收到结束通知；
     * 同事务取消其他会话中未终态的订单（含待确认约定），释放占用并留系统消息。
     */
    private void resolveDemand(TradeOrder order) {
        if (order.getSourceDemandId() == null) {
            return;
        }
        DemandCompletionPort.ResolveOutcome outcome = demandCompletionPort.onOrderCompleted(
                order.getSourceDemandId(), order.getId(), order.getOwnerId());
        if (outcome == null || outcome.otherContacts().isEmpty()) {
            return;
        }
        List<Long> conversationIds = outcome.otherContacts().stream()
                .map(DemandCompletionPort.OtherContact::conversationId)
                .distinct()
                .toList();
        for (TradeOrder other : orderRepository.findActiveBySourceConversationIds(conversationIds, TERMINAL_STAGES)) {
            if (other.getId().equals(order.getId())) {
                continue;
            }
            TradeOrder locked = orderRepository.lockById(other.getId()).orElse(null);
            if (locked == null || locked.getStage().terminal()) {
                continue;
            }
            orderService.cancel(locked, locked.getStage().name(), OrderStage.CANCELLED.name(),
                    "求租已成交", null, "ORDER_CANCELLED", Map.of("reason", "demandResolved"));
            conversationService.sendSystemMessage(locked.getSourceConversationId(),
                    "该求租已通过其他物主完成交易，本会话的订单已自动取消（仍可聊天）。");
        }
    }

    /** 最新修订是否为 CONFIRMED。 */
    public boolean handoverConfirmed(TradeOrder order, HandoverKind kind) {
        return handoverRepository.findLatestByOrderAndKind(order.getId(), kind)
                .map(h -> h.getStatus() == HandoverStatus.CONFIRMED)
                .orElse(false);
    }

    /** 归还交接是否已提交（最新修订存在，等待对方确认中）。 */
    private boolean returnSubmitted(TradeOrder order) {
        return handoverRepository.findLatestByOrderAndKind(order.getId(), HandoverKind.RETURN)
                .isPresent();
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

    private static String title(TradeOrder order) {
        Object t = order.getSnapshot().get("item") instanceof Map<?, ?> m ? m.get("title") : null;
        return t == null ? "订单" : t.toString();
    }
}
