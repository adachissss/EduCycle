package com.educycle.trade.domain;

/** 款项结算方式（05 §3.6）：线下为主，平台不托管资金。 */
public enum SettlementMethod {
    CASH, QR_DIRECT, OFFLINE, DEPOSIT_OFFSET
}
