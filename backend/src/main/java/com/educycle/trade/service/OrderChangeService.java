package com.educycle.trade.service;

import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.trade.domain.ChangeStatus;
import com.educycle.trade.domain.ChangeType;
import com.educycle.trade.domain.HandoverStatus;
import com.educycle.trade.domain.OrderChange;
import com.educycle.trade.domain.OrderStage;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.repository.HandoverRecordRepository;
import com.educycle.trade.repository.OrderChangeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * 取消申请（05 §3.5）：已锁定约定不可修改条件，须双方同意取消后释放预约；
 * 同一订单至多一条 PENDING。
 */
@Service
public class OrderChangeService {

    private final OrderChangeRepository changeRepository;
    private final HandoverRecordRepository handoverRepository;
    private final TradeOrderService orderService;

    public OrderChangeService(OrderChangeRepository changeRepository,
                              HandoverRecordRepository handoverRepository,
                              TradeOrderService orderService) {
        this.changeRepository = changeRepository;
        this.handoverRepository = handoverRepository;
        this.orderService = orderService;
    }

    /** 发起取消：仅 CANCEL；阶段约束 + 同类型唯一 PENDING。 */
    @Transactional
    public void propose(long actorId, long orderId, String changeType, Map<String, Object> proposal) {
        ChangeType type = parseType(changeType);
        TradeOrder order = orderService.requireTrader(orderId, actorId, true);
        if (order.getStage().terminal()) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "订单已结束，不能变更");
        }
        requireStageForCancel(order);
        if (changeRepository.findFirstByOrderIdAndChangeTypeAndStatus(orderId, type, ChangeStatus.PENDING).isPresent()) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "已存在未处理的取消申请");
        }
        OrderChange change = new OrderChange();
        change.setOrderId(orderId);
        change.setChangeType(type);
        change.setProposal(proposal == null ? new HashMap<>() : proposal);
        change.setProposedBy(actorId);
        change.setStatus(ChangeStatus.PENDING);
        changeRepository.save(change);
        long eventId = orderService.recordEvent(order, "CHANGE_PROPOSED", null, null, actorId,
                type.name(), Map.of("changeId", change.getId()));
        orderService.notify(order, other(order, actorId), "CHANGE_PROPOSED", "CHANGE_PROPOSED:" + eventId,
                "收到取消申请", "「" + title(order) + "」收到取消申请，请处理。", order.getId());
    }

    /** 对方同意：重查阶段约束与可取消条件后取消订单。 */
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
        long eventId = orderService.recordEvent(order, "CHANGE_REJECTED", null, null, actorId,
                reason, Map.of("changeId", changeId));
        orderService.notify(order, change.getProposedBy(), "CHANGE_REJECTED",
                "CHANGE_REJECTED:" + eventId, "取消申请被拒绝",
                "「" + title(order) + "」的取消申请被拒绝。", order.getId());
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
                "CHANGE_WITHDRAWN:" + eventId, "取消申请已撤回",
                "「" + title(order) + "」的取消申请已被撤回。", order.getId());
    }

    // ---------- 内部 ----------

    private void requireStageForCancel(TradeOrder order) {
        if (order.getStage() != OrderStage.AWAITING_HANDOVER
                && order.getStage() != OrderStage.RENTING
                && order.getStage() != OrderStage.AWAITING_RETURN) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "当前阶段不能取消");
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

    /** 当前流程仅开放 CANCEL；其余条件变更类型在锁定后不可用。 */
    static ChangeType parseType(String s) {
        ChangeType type;
        try {
            type = ChangeType.valueOf(s == null ? "" : s.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "changeType 取值应为 CANCEL");
        }
        if (type != ChangeType.CANCEL) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "已锁定约定仅支持取消申请，其余条件不可变更");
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
