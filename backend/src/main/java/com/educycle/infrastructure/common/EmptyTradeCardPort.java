package com.educycle.infrastructure.common;

import java.util.Optional;

/** TradeCardPort 占位实现：交易模块提供真实实现后让位。 */
public class EmptyTradeCardPort implements TradeCardPort {

    @Override
    public Optional<TradeCardView> view(long tradeEventId, long viewerId) {
        return Optional.empty();
    }
}
