package com.educycle.trade.domain;

/** 交接单状态（05 §3.5）：修订置 SUPERSEDED，确认行保留。 */
public enum HandoverStatus {
    SUBMITTED, CONFIRMED, SUPERSEDED
}
