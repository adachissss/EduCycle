package com.educycle.infrastructure.common;

import java.util.Optional;

/**
 * 订单视图端口（05 交易模块实现；05 前返回 empty，接口契约固定）。
 * 供消息模块（04）做订单会话参与者校验与会话列表订单摘要展示。
 */
public interface OrderViewPort {

    /** 订单摘要；订单不存在或用户非订单参与者返回 empty。 */
    Optional<OrderSummary> findForParticipant(long orderId, long userId);

    record OrderSummary(long id, String orderNo, String orderType, String stage,
                        Long itemId, long buyerId, long ownerId) {
    }
}
