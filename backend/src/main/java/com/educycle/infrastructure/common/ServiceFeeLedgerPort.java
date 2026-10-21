package com.educycle.infrastructure.common;

/**
 * 服务费台账端口（07 §1 写入规则；05 完成判定同事务调用）。
 * SERVICE_FEE 款项结清且收款方为平台运营账号时入账平台收入；否则空操作。
 */
public interface ServiceFeeLedgerPort {

    /** 订单完成时入账服务费收入（幂等：fund_id 唯一约束）。 */
    void recordServiceFeeOnCompletion(long orderId);
}
