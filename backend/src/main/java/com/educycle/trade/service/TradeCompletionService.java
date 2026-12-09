package com.educycle.trade.service;

import com.educycle.trade.domain.HandoverKind;
import com.educycle.trade.domain.TradeOrder;

/**
 * 完成条件统一判定（05 §2）：状态推进依据交接双方确认，不依赖逐笔款项记录；
 * dispute_flag 为真时暂停自动完成。
 * 出售交接双方确认 → 完成（已售出）；租赁租出双方确认 → 租用中；
 * 租赁归还双方确认（含押金处理声明）→ 完成（恢复可租或下架）。
 * 来源求租的订单完成时联动需求结束（08 §4.3）。
 */
public interface TradeCompletionService {

    /** 阶段推进判定（05 §2 流转表）；调用方须持有订单行锁的同事务内调用。 */
    void evaluate(long orderId);

    /** 最新修订是否为 CONFIRMED。 */
    boolean handoverConfirmed(TradeOrder order, HandoverKind kind);
}
