package com.educycle.trade.service;

import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.messaging.service.ConversationService;
import com.educycle.trade.domain.ChangeStatus;
import com.educycle.trade.domain.ChangeType;
import com.educycle.trade.domain.HandoverStatus;
import com.educycle.trade.domain.OrderChange;
import com.educycle.trade.domain.OrderStage;
import com.educycle.trade.domain.OrderType;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.repository.HandoverRecordRepository;
import com.educycle.trade.repository.OrderChangeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 订单变更（05 §3.5）：
 * - CANCEL：已锁定约定不可修改条件，双方同意取消后释放预约；
 * - RETURN_SCHEDULE：租赁中提前/延期归还，双方确认后更新生效归还时间/地点，原约定快照不变。
 * 同一订单同时至多一条 PENDING 变更。
 */
@Service
public class OrderChangeService {

    private final OrderChangeRepository changeRepository;
    private final HandoverRecordRepository handoverRepository;
    private final TradeOrderService orderService;
    private final ConversationService conversationService;

    public OrderChangeService(OrderChangeRepository changeRepository,
                              HandoverRecordRepository handoverRepository,
                              TradeOrderService orderService,
                              ConversationService conversationService) {
        this.changeRepository = changeRepository;
        this.handoverRepository = handoverRepository;
        this.orderService = orderService;
        this.conversationService = conversationService;
    }

    /** 发起变更：CANCEL 或 RETURN_SCHEDULE；阶段约束 + 同订单唯一 PENDING。 */
    @Transactional
    public void propose(long actorId, long orderId, String changeType, Map<String, Object> proposal) {
        ChangeType type = parseType(changeType);
        TradeOrder order = orderService.requireTrader(orderId, actorId, true);
        if (order.getStage().terminal()) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "订单已结束，不能变更");
        }
        if (changeRepository.findFirstByOrderIdAndStatus(orderId, ChangeStatus.PENDING).isPresent()) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "已有未处理的变更");
        }
        Map<String, Object> normalized = proposal == null ? new HashMap<>() : new HashMap<>(proposal);
        if (type == ChangeType.CANCEL) {
            requireStageForCancel(order);
        } else {
            requireStageForReturnChange(order);
            normalized = normalizeReturnProposal(order, proposal);
        }
        OrderChange change = new OrderChange();
        change.setOrderId(orderId);
        change.setChangeType(type);
        change.setProposal(normalized);
        change.setProposedBy(actorId);
        change.setStatus(ChangeStatus.PENDING);
        changeRepository.save(change);
        long eventId = orderService.recordEvent(order, "CHANGE_PROPOSED", null, null, actorId,
                type.name(), Map.of("changeId", change.getId()));
        boolean isReturn = type == ChangeType.RETURN_SCHEDULE;
        orderService.notify(order, other(order, actorId), "CHANGE_PROPOSED", "CHANGE_PROPOSED:" + eventId,
                isReturn ? "收到归还变更申请" : "收到取消申请",
                "「" + title(order) + "」" + (isReturn ? "收到归还时间变更申请，请确认。" : "收到取消申请，请处理。"),
                order.getId());
    }

    /** 对方同意：取消单直接取消；归还变更更新订单生效归还时间/地点。 */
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
        if (change.getChangeType() == ChangeType.RETURN_SCHEDULE) {
            requireStageForReturnChange(order);
            ReturnProposal p = readReturnProposal(change.getProposal());
            if (!p.returnAt().isAfter(Instant.now())) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "新归还时间已过，请重新申请");
            }
            order.setEffectiveReturnAt(p.returnAt());
            order.setEffectiveReturnPlaceId(p.meetingPlaceId());
            order.setEffectiveReturnPlaceText(p.meetingPlaceText());
            orderService.saveOrder(order);
            change.setStatus(ChangeStatus.ACCEPTED);
            change.setRespondedBy(actorId);
            change.setRespondedAt(Instant.now());
            changeRepository.save(change);
            long eventId = orderService.recordEvent(order, "CHANGE_ACCEPTED", null, null, actorId,
                    ChangeType.RETURN_SCHEDULE.name(), Map.of("changeId", changeId));
            orderService.notify(order, change.getProposedBy(), "CHANGE_ACCEPTED", "CHANGE_ACCEPTED:" + eventId,
                    "归还变更已同意", "「" + title(order) + "」的归还时间已调整为 "
                            + p.returnDate() + " " + p.timeText() + "。", order.getId());
            String text = "归还时间已由双方确认调整为 " + p.returnDate() + " " + p.timeText()
                    + "，地点：" + orderService.placeDisplay(p.meetingPlaceId(), p.meetingPlaceText())
                    + (p.rentAdjustmentCents() == 0 ? "。" : "；租金调整 "
                    + (p.rentAdjustmentCents() > 0 ? "补收 " : "退还 ")
                    + Math.abs(p.rentAdjustmentCents()) / 100.0 + " 元（线下处理）。");
            if (order.getSourceConversationId() != null) {
                conversationService.sendSystemMessage(order.getSourceConversationId(), text);
            }
            return;
        }
        requireStageForCancel(order);
        requireCancellable(order);
        orderService.cancel(order, order.getStage().name(), OrderStage.CANCELLED.name(),
                "对方同意取消", actorId, "CHANGE_ACCEPTED", Map.of("changeId", changeId));
        change.setStatus(ChangeStatus.ACCEPTED);
        change.setRespondedBy(actorId);
        change.setRespondedAt(Instant.now());
        changeRepository.save(change);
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
        boolean isReturn = change.getChangeType() == ChangeType.RETURN_SCHEDULE;
        long eventId = orderService.recordEvent(order, "CHANGE_REJECTED", null, null, actorId,
                reason, Map.of("changeId", changeId));
        orderService.notify(order, change.getProposedBy(), "CHANGE_REJECTED",
                "CHANGE_REJECTED:" + eventId, isReturn ? "归还变更被拒绝" : "取消申请被拒绝",
                "「" + title(order) + "」的" + (isReturn ? "归还变更" : "取消申请") + "被拒绝。", order.getId());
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
        boolean isReturn = change.getChangeType() == ChangeType.RETURN_SCHEDULE;
        long eventId = orderService.recordEvent(order, "CHANGE_WITHDRAWN", null, null, actorId,
                null, Map.of("changeId", changeId));
        orderService.notify(order, other(order, actorId), "CHANGE_WITHDRAWN",
                "CHANGE_WITHDRAWN:" + eventId, isReturn ? "归还变更已撤回" : "取消申请已撤回",
                "「" + title(order) + "」的" + (isReturn ? "归还变更" : "取消申请") + "已被撤回。", order.getId());
    }

    // ---------- 内部 ----------

    private void requireStageForCancel(TradeOrder order) {
        if (order.getStage() != OrderStage.AWAITING_HANDOVER
                && order.getStage() != OrderStage.RENTING
                && order.getStage() != OrderStage.AWAITING_RETURN) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "当前阶段不能取消");
        }
    }

    private void requireStageForReturnChange(TradeOrder order) {
        if (order.getOrderType() != OrderType.RENTAL || order.getStage() != OrderStage.RENTING) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "仅租出中的租赁订单可调整归还时间");
        }
    }

    /** 取消前置：无已确认交接、无未决争议。 */
    private void requireCancellable(TradeOrder order) {
        if (handoverRepository.findLatestPerKind(order.getId()).stream()
                .anyMatch(h -> h.getStatus() == HandoverStatus.CONFIRMED)) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "已确认交接的订单不能取消");
        }
        if (Boolean.TRUE.equals(order.getDisputeFlag())) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "存在未决争议的订单不能取消");
        }
    }

    private Map<String, Object> normalizeReturnProposal(TradeOrder order, Map<String, Object> raw) {
        ReturnProposal p = parseReturnProposal(order, raw);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("direction", p.direction());
        m.put("returnDate", p.returnDate().toString());
        m.put("returnMeetingTime", p.returnAt().toString());
        if (p.meetingPlaceId() != null) {
            m.put("returnMeetingPlaceId", String.valueOf(p.meetingPlaceId()));
        }
        if (p.meetingPlaceText() != null) {
            m.put("returnMeetingPlaceText", p.meetingPlaceText());
        }
        m.put("rentAdjustmentCents", p.rentAdjustmentCents());
        if (!p.note().isEmpty()) {
            m.put("note", p.note());
        }
        return m;
    }

    private ReturnProposal parseReturnProposal(TradeOrder order, Map<String, Object> raw) {
        if (raw == null || raw.get("returnMeetingTime") == null) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "请选择新的归还时间和地点");
        }
        Instant at = parseInstant(raw.get("returnMeetingTime"));
        Long placeId = raw.get("returnMeetingPlaceId") == null
                ? null : parseLong(raw.get("returnMeetingPlaceId"));
        String placeText = raw.get("returnMeetingPlaceText") == null
                ? null : String.valueOf(raw.get("returnMeetingPlaceText"));
        TradeOrderService.PlaceRef place = orderService.resolvePlace(placeId, placeText, "归还地点");
        long adjustment = raw.get("rentAdjustmentCents") == null ? 0L : parseLong(raw.get("rentAdjustmentCents"));
        String note = raw.get("note") == null ? "" : String.valueOf(raw.get("note")).trim();
        if (note.length() > 200) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "备注不能超过 200 字");
        }
        Instant now = Instant.now();
        if (!at.isAfter(now)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "新归还时间需晚于当前时间");
        }
        Instant baseline = order.getEffectiveReturnAt() != null ? order.getEffectiveReturnAt() : order.getReturnMeetingTime();
        if (baseline == null && order.getReturnDueDate() != null) {
            baseline = order.getReturnDueDate().atTime(23, 59).atZone(TradeOrderService.ZONE).toInstant();
        }
        if (baseline == null) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "订单缺少原归还时间");
        }
        if (at.equals(baseline)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "新归还时间需不同于当前归还时间");
        }
        boolean early = at.isBefore(baseline);
        if (early && adjustment > 0) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "提前归还不能补收租金");
        }
        if (!early && adjustment < 0) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "延期归还不能退还租金");
        }
        LocalDate date = at.atZone(TradeOrderService.ZONE).toLocalDate();
        return new ReturnProposal(early ? "EARLY" : "LATE", date, at,
                at.atZone(TradeOrderService.ZONE).toLocalTime().withSecond(0).withNano(0).toString(),
                place.id(), place.text(), adjustment, note);
    }

    private ReturnProposal readReturnProposal(Map<String, Object> proposal) {
        if (proposal == null) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "归还变更内容缺失");
        }
        Instant at = parseInstant(proposal.get("returnMeetingTime"));
        Long placeId = proposal.get("returnMeetingPlaceId") == null
                ? null : parseLong(proposal.get("returnMeetingPlaceId"));
        String placeText = proposal.get("returnMeetingPlaceText") == null
                ? null : String.valueOf(proposal.get("returnMeetingPlaceText"));
        long adjustment = proposal.get("rentAdjustmentCents") == null ? 0L : parseLong(proposal.get("rentAdjustmentCents"));
        String direction = proposal.get("direction") == null ? "LATE" : String.valueOf(proposal.get("direction"));
        String note = proposal.get("note") == null ? "" : String.valueOf(proposal.get("note"));
        return new ReturnProposal(direction, at.atZone(TradeOrderService.ZONE).toLocalDate(), at,
                at.atZone(TradeOrderService.ZONE).toLocalTime().withSecond(0).withNano(0).toString(),
                placeId, placeText, adjustment, note);
    }

    private static Instant parseInstant(Object o) {
        try {
            return Instant.parse(String.valueOf(o));
        } catch (DateTimeParseException e) {
            try {
                return OffsetDateTime.parse(String.valueOf(o)).toInstant();
            } catch (DateTimeParseException ex) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "归还时间格式不正确");
            }
        }
    }

    private static long parseLong(Object o) {
        if (o instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(o));
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "数值格式不正确");
        }
    }

    private record ReturnProposal(String direction, LocalDate returnDate, Instant returnAt, String timeText,
                                  Long meetingPlaceId, String meetingPlaceText,
                                  long rentAdjustmentCents, String note) {
    }

    /** 当前开放 CANCEL / RETURN_SCHEDULE；其余条件变更类型在锁定后不可用。 */
    static ChangeType parseType(String s) {
        ChangeType type;
        try {
            type = ChangeType.valueOf(s == null ? "" : s.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "changeType 取值应为 CANCEL / RETURN_SCHEDULE");
        }
        if (type != ChangeType.CANCEL && type != ChangeType.RETURN_SCHEDULE) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "已锁定约定仅支持取消或归还时间变更");
        }
        return type;
    }

    private static long other(TradeOrder order, long userId) {
        return order.getBuyerId().equals(userId) ? order.getOwnerId() : order.getBuyerId();
    }

    private static String title(TradeOrder order) {
        Object t = order.getSnapshot().get("item") instanceof Map<?, ?> m ? m.get("title") : null;
        return t == null ? "订单" : t.toString();
    }
}
