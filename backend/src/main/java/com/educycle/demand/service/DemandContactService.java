package com.educycle.demand.service;

import com.educycle.demand.dto.DemandDto;
import com.educycle.infrastructure.common.DemandContactPort;

import java.util.List;

/**
 * 求租反向联系（08 §4）：物主在求租墙选择自己的一件在租商品联系求租者，建立/复用商品会话。
 * 一个（需求, 物主）只有一条联系记录和一个会话；后续约定、订单、交接复用 05 租赁流程。
 */
public interface DemandContactService extends DemandContactPort {

    /** 联系结果：created=false 表示已有联系记录，直接返回原会话（幂等）。 */
    record ContactResult(DemandDto.ContactResponse response, boolean created) {
    }

    ContactResult contact(long me, long demandId, DemandDto.ContactRequest req);

    /** 需求回应列表：发布者与后台可见。 */
    List<DemandDto.ContactItem> contacts(long me, long demandId, boolean backend);
}
