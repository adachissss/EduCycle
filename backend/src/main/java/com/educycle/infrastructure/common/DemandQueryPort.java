package com.educycle.infrastructure.common;

import java.util.Optional;

/**
 * 求租需求查询端口（08 §3；05 发起约定与订单回溯使用）。
 * 需求存在、ACTIVE 且发布者 = userId 时可在其上下文中发起约定。
 */
public interface DemandQueryPort {

    boolean isOrderableDemand(long demandId, long userId);

    /** 需求不可用原因（报错文案）：已成交 / 已过期 / 其他不可用；默认通用文案。 */
    default String unavailableReason(long demandId) {
        return "求租需求不可用";
    }

    /** 需求摘要（订单详情回溯来源求租）；不存在时 empty。 */
    default Optional<DemandRef> findDemand(long demandId) {
        return Optional.empty();
    }

    record DemandRef(long id, String title, String status, long publisherId) {
    }
}
