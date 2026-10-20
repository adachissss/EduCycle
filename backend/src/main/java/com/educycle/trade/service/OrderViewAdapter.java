package com.educycle.trade.service;

import com.educycle.infrastructure.common.OrderViewPort;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.repository.TradeOrderRepository;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * OrderViewPort 真实实现（05 交付）：订单会话创建/消息能力校验时查订单；
 * 自动替换 PlaceholderAdapters 中的空实现。
 */
@Service
public class OrderViewAdapter implements OrderViewPort {

    private final TradeOrderRepository orderRepository;

    public OrderViewAdapter(TradeOrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @Override
    public Optional<OrderViewPort.OrderSummary> findForParticipant(long orderId, long userId) {
        return orderRepository.findById(orderId)
                .filter(o -> o.isParticipant(userId))
                .map(o -> new OrderViewPort.OrderSummary(
                        o.getId(), o.getOrderNo(), o.getOrderType().name(),
                        o.getStage().name(), o.getItemId(), o.getBuyerId(), o.getOwnerId()));
    }
}
