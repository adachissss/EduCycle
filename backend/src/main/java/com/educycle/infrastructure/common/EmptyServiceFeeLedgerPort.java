package com.educycle.infrastructure.common;

/** 07 台账模块实现前的占位实现。 */
public class EmptyServiceFeeLedgerPort implements ServiceFeeLedgerPort {

    @Override
    public void recordServiceFeeOnCompletion(long orderId) {
    }
}
