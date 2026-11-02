package com.educycle.demand.domain;

/**
 * 求租联系状态（08 §4）：OPEN 已联系、ORDERED 对应订单已成交、CLOSED 需求已由其他物主解决。
 */
public enum DemandContactStatus {
    OPEN, ORDERED, CLOSED
}
