package com.educycle.trade.service;

import com.educycle.trade.domain.OrderStage;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.repository.TradeOrderRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * 订单响应超时（05 §3.3）：每 30 秒扫描 response_deadline_at 到期的 PENDING_RESPONSE
 * 订单（FOR UPDATE SKIP LOCKED），自动取消并释放占用；扫描幂等。
 */
@Component
public class OrderTimeoutTask {

    private final TradeOrderRepository orderRepository;
    private final TradeOrderService orderService;

    public OrderTimeoutTask(TradeOrderRepository orderRepository, TradeOrderService orderService) {
        this.orderRepository = orderRepository;
        this.orderService = orderService;
    }

    @Scheduled(fixedDelay = 30_000, initialDelay = 15_000)
    @Transactional
    public void processExpiredResponses() {
        List<TradeOrder> expired = orderRepository.findExpiredPendingResponse();
        for (TradeOrder row : expired) {
            TradeOrder order = orderRepository.lockById(row.getId()).orElse(null);
            if (order == null || order.getStage() != OrderStage.PENDING_RESPONSE) {
                continue;
            }
            if (!Instant.now().isAfter(order.getResponseDeadlineAt())) {
                continue;
            }
            orderService.cancel(order, OrderStage.PENDING_RESPONSE.name(),
                    OrderStage.CANCELLED.name(), "响应超时", null, "RESPONSE_TIMEOUT", null);
        }
    }
}
