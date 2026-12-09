package com.educycle.ledger.service;

import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.ledger.dto.LedgerDto;

import java.time.LocalDate;

/**
 * 服务台账（07 §2/§3）：线下款项核对、服务收支查询、手工录入成本。
 * 写入规则：INCOME 只由服务费款项结清产生（05 完成判定同事务 upsert）；
 * 手工录入只允许 EXPENSE。
 */
public interface LedgerService {

    PageResponse<LedgerDto.FundItem> fundsPage(long actorId, LocalDate from, LocalDate to,
                                               String fundType, String orderNo,
                                               String settlement, Boolean confirmed,
                                               PageQuery query);

    PageResponse<LedgerDto.ServiceItem> servicePage(long actorId, LocalDate from, LocalDate to,
                                                    String direction, PageQuery query);

    /** 录入成本：只允许 EXPENSE；须附凭证或说明；记审计。 */
    LedgerDto.ServiceItem recordExpense(long actorId, LedgerDto.ExpenseRequest req);

    /**
     * SERVICE_FEE 款项结清、收款方为平台运营账号时入账平台收入；
     * fund_id 唯一约束保证同一业务来源唯一入账。非平台收款或未结清时空操作。
     */
    void recordServiceFeeOnCompletion(long orderId);
}
