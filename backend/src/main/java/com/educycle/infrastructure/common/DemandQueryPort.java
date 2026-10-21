package com.educycle.infrastructure.common;

/**
 * 求租需求查询端口（08 §3；05 下单校验使用）。
 * 需求存在、ACTIVE 且发布者 = userId 时可在其上下文中创建订单。
 */
public interface DemandQueryPort {

    boolean isOrderableDemand(long demandId, long userId);
}
