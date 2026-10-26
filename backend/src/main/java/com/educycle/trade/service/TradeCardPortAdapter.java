package com.educycle.trade.service;

import com.educycle.infrastructure.common.TradeCardPort;
import com.educycle.trade.domain.HandoverRecord;
import com.educycle.trade.domain.OrderEvent;
import com.educycle.trade.domain.OrderStage;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.repository.HandoverRecordRepository;
import com.educycle.trade.repository.OrderEventRepository;
import com.educycle.trade.repository.TradeOrderRepository;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;

/**
 * 交易卡片视图（04 读取，05 实现）：按 order_event 返回订单当前最新内容，
 * 卡片状态与可操作项始终反映现状（读取卡片不代表同意约定）。
 */
@Service
public class TradeCardPortAdapter implements TradeCardPort {

    private final OrderEventRepository eventRepository;
    private final TradeOrderRepository orderRepository;
    private final HandoverRecordRepository handoverRepository;
    private final TradeOrderService orderService;

    public TradeCardPortAdapter(OrderEventRepository eventRepository,
                                TradeOrderRepository orderRepository,
                                HandoverRecordRepository handoverRepository,
                                @Lazy TradeOrderService orderService) {
        this.eventRepository = eventRepository;
        this.orderRepository = orderRepository;
        this.handoverRepository = handoverRepository;
        this.orderService = orderService;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TradeCardView> view(long tradeEventId, long viewerId) {
        OrderEvent e = eventRepository.findById(tradeEventId).orElse(null);
        if (e == null) {
            return Optional.empty();
        }
        TradeOrder o = orderRepository.findById(e.getOrderId()).orElse(null);
        if (o == null) {
            return Optional.empty();
        }
        Map<String, Object> details = e.getDetails() == null ? Map.of() : e.getDetails();
        Long handoverId = TradeOrderService.asLongOrNull(details.get("handoverId"));
        Long changeId = TradeOrderService.asLongOrNull(details.get("changeId"));
        Long targetId = handoverId != null ? handoverId : changeId;

        HandoverView handover = null;
        if (handoverId != null) {
            HandoverRecord h = handoverRepository.findById(handoverId).orElse(null);
            if (h != null) {
                handover = new HandoverView(h.getId(), h.getKind().name(), h.getRevision(),
                        h.getStatus().name(), String.valueOf(h.getSubmittedBy()),
                        h.getItemState(), h.getSettlementSummary());
            }
        }

        return Optional.of(new TradeCardView(e.getEventType(), o.getId(), targetId,
                summaryOf(e, orderService.titleOf(o)), o.getOrderType().name(), o.getStage().name(),
                orderService.titleOf(o), agreementOf(o), handover,
                orderService.allowedActions(o, viewerId, false)));
    }

    /** 约定当前最新条件与双方确认进度（与约定卡片/列表同一口径）。 */
    private AgreementView agreementOf(TradeOrder o) {
        @SuppressWarnings("unchecked")
        Map<String, Object> a = o.getSnapshot().get("agreement") instanceof Map<?, ?> m
                ? (Map<String, Object>) m : Map.of();
        boolean locked = o.getStage() != OrderStage.PENDING_RESPONSE;
        return new AgreementView(
                TradeOrderService.asLong(a.get("listPriceCents"), null),
                o.getUnitPriceCents(), o.getBaseRentCents(), o.getDepositCents(),
                o.getRentDays(),
                o.getStartDate() == null ? null : o.getStartDate().toString(),
                o.getReturnDueDate() == null ? null : o.getReturnDueDate().toString(),
                orderService.placeName(o.getMeetingPlaceId()),
                o.getMeetingTime(),
                orderService.placeName(o.getReturnMeetingPlaceId()),
                o.getReturnMeetingTime(),
                a.get("note") instanceof String s ? s : "",
                TradeOrderService.asLong(a.get("dueAtHandoverCents"), o.getUnitPriceCents()),
                TradeOrderService.asLong(a.get("dueAtReturnCents"), 0L),
                o.getStage() == OrderStage.PENDING_RESPONSE ? o.getResponseDeadlineAt() : null,
                o.getAgreementRevision(), o.getOwnerConfirmedAt(), o.getBuyerConfirmedAt(),
                locked);
    }

    /** 卡片摘要（与卡片消息文本同口径，供会话列表预览）。 */
    private String summaryOf(OrderEvent e, String itemTitle) {
        String label = switch (e.getEventType()) {
            case "AGREEMENT_SENT" -> "发送了交易约定";
            case "AGREEMENT_UPDATED" -> "修改了交易约定";
            case "AGREEMENT_CONFIRMED" -> "确认了交易约定";
            case "AGREEMENT_LOCKED" -> "交易约定已锁定";
            case "AGREEMENT_REJECTED" -> "拒绝了交易约定";
            case "AGREEMENT_WITHDRAWN" -> "撤回了交易约定";
            case "RESPONSE_TIMEOUT" -> "交易约定已超时取消";
            case "HANDOVER_SUBMITTED" -> "提交了交接单";
            case "HANDOVER_CONFIRMED" -> "交接已确认";
            case "CHANGE_PROPOSED" -> "提出取消申请";
            case "CHANGE_ACCEPTED" -> "取消申请已接受";
            case "CHANGE_REJECTED" -> "取消申请被拒绝";
            case "CHANGE_WITHDRAWN" -> "取消申请已撤回";
            default -> "订单更新";
        };
        return "「" + itemTitle + "」" + label;
    }
}
