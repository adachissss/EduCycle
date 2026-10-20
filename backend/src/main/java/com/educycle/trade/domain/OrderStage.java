package com.educycle.trade.domain;

/** 订单业务阶段（05 §2）；逾期由 return_due_date 与阶段计算展示，不单独成阶段。 */
public enum OrderStage {
    PENDING_RESPONSE, AWAITING_HANDOVER, RENTING, AWAITING_RETURN,
    AWAITING_SETTLEMENT, COMPLETED, CANCELLED, ABNORMAL_CLOSED;

    /** 终态：不再参与完成判定与变更。 */
    public boolean terminal() {
        return this == COMPLETED || this == CANCELLED || this == ABNORMAL_CLOSED;
    }
}
