package com.educycle.demand.domain;

/**
 * 求租需求状态（08 §1）：DRAFT → PENDING → ACTIVE → RESOLVED/CLOSED/EXPIRED；
 * PENDING 驳回退回 DRAFT（可修改后重新提交）；ACTIVE 修改后回到 PENDING 重新审核。
 */
public enum DemandStatus {
    DRAFT, PENDING, ACTIVE, RESOLVED, CLOSED, EXPIRED;

    /** 终态：不可再变更。 */
    public boolean terminal() {
        return this == RESOLVED || this == CLOSED || this == EXPIRED;
    }
}
