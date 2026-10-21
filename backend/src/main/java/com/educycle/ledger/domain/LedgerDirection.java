package com.educycle.ledger.domain;

/** 服务台账方向（07 §1）：INCOME 只由服务费款项结清产生；EXPENSE 允许后台手工录入。 */
public enum LedgerDirection {
    INCOME,
    EXPENSE
}
