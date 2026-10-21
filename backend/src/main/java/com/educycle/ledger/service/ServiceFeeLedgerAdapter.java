package com.educycle.ledger.service;

import com.educycle.infrastructure.common.ServiceFeeLedgerPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 05 完成判定 → 07 台账的适配：真实实现让位 PlaceholderAdapters 占位 Bean。 */
@Service
public class ServiceFeeLedgerAdapter implements ServiceFeeLedgerPort {

    private final LedgerService ledgerService;

    public ServiceFeeLedgerAdapter(LedgerService ledgerService) {
        this.ledgerService = ledgerService;
    }

    @Override
    @Transactional
    public void recordServiceFeeOnCompletion(long orderId) {
        ledgerService.recordServiceFeeOnCompletion(orderId);
    }
}
