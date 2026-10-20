package com.educycle.infrastructure.common;

import java.util.Optional;

/** 05 交易模块实现前的占位实现。 */
public class EmptyOrderViewPort implements OrderViewPort {

    @Override
    public Optional<OrderSummary> findForParticipant(long orderId, long userId) {
        return Optional.empty();
    }
}
