package com.educycle.trade.service;

import java.util.Map;

/**
 * 订单变更（05 §3.5）：
 * - CANCEL：已锁定约定不可修改条件，双方同意取消后释放预约；
 * - RETURN_SCHEDULE：租赁中提前/延期归还，双方确认后更新生效归还时间/地点，原约定快照不变。
 * 同一订单同时至多一条 PENDING 变更。
 */
public interface OrderChangeService {

    /** 发起变更：CANCEL 或 RETURN_SCHEDULE；阶段约束 + 同订单唯一 PENDING。 */
    void propose(long actorId, long orderId, String changeType, Map<String, Object> proposal);

    /** 对方同意：取消单直接取消；归还变更更新订单生效归还时间/地点。 */
    void accept(long actorId, long changeId);

    void reject(long actorId, long changeId, String reason);

    void withdraw(long actorId, long changeId);
}
