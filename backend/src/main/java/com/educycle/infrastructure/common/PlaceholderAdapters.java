package com.educycle.infrastructure.common;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 跨模块端口的占位实现：真实实现（04 消息 / 06 治理）提供同类型 Bean 后自动让位，
 * 避免同类型多 Bean 冲突。
 */
@Configuration
public class PlaceholderAdapters {

    @Bean
    @ConditionalOnMissingBean(UserNotifier.class)
    public UserNotifier placeholderUserNotifier() {
        return new LogUserNotifier();
    }

    @Bean
    @ConditionalOnMissingBean(SanctionQueryPort.class)
    public SanctionQueryPort placeholderSanctionQueryPort() {
        return new EmptySanctionQueryPort();
    }

    @Bean
    @ConditionalOnMissingBean(OrderViewPort.class)
    public OrderViewPort placeholderOrderViewPort() {
        return new EmptyOrderViewPort();
    }

    @Bean
    @ConditionalOnMissingBean(ServiceFeeLedgerPort.class)
    public ServiceFeeLedgerPort placeholderServiceFeeLedgerPort() {
        return new EmptyServiceFeeLedgerPort();
    }

    @Bean
    @ConditionalOnMissingBean(DemandQueryPort.class)
    public DemandQueryPort placeholderDemandQueryPort() {
        return new EmptyDemandQueryPort();
    }

    @Bean
    @ConditionalOnMissingBean(TradeCardPort.class)
    public TradeCardPort placeholderTradeCardPort() {
        return new EmptyTradeCardPort();
    }

    @Bean
    @ConditionalOnMissingBean(TradeCardMessagePort.class)
    public TradeCardMessagePort placeholderTradeCardMessagePort() {
        return new EmptyTradeCardMessagePort();
    }
}
