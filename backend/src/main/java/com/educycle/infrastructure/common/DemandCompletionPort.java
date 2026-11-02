package com.educycle.infrastructure.common;

import java.util.List;

/**
 * 求租完成联动端口（05 订单完成 → 08 需求状态；08 实现）。
 * 订单 COMPLETED 且来源求租非空时调用：需求置 RESOLVED、该物主联系记录回填订单、其他物主联系记录关闭并通知。
 * 返回其他物主会话，由 05 取消其中未终态订单。
 */
public interface DemandCompletionPort {

    ResolveOutcome onOrderCompleted(long demandId, long completedOrderId, long ownerId);

    record ResolveOutcome(String demandTitle, List<OtherContact> otherContacts) {
    }

    /** 同一需求下未成交物主的联系记录。 */
    record OtherContact(long ownerId, long conversationId) {
    }
}
