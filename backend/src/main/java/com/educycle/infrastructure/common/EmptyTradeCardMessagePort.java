package com.educycle.infrastructure.common;

/** TradeCardMessagePort 占位实现：消息模块提供真实实现后让位。 */
public class EmptyTradeCardMessagePort implements TradeCardMessagePort {

    @Override
    public void sendCard(long conversationId, long senderId, String text, long tradeEventId) {
        // 占位：不落库
    }
}
