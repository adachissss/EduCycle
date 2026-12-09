package com.educycle.trade.service;

import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.trade.dto.OrderAdminDto;

import java.time.Instant;

/** 后台订单管理（05 §3.7）：列表、详情、异常关单。 */
public interface TradeAdminService {

    /** 后台订单查询：stage/orderType/dispute/buyer/owner/created 区间过滤。 */
    PageResponse<OrderAdminDto.ListItem> list(String stage, String orderType, Boolean dispute,
                                              Long buyerId, Long ownerId,
                                              Instant createdFrom, Instant createdTo,
                                              PageQuery query);

    /** 后台详情：学生端详情（backend=true 放开参与者限制）。 */
    com.educycle.trade.dto.OrderDto.DetailResponse detail(long orderId);

    /**
     * 异常关单（05 §3.7）：释放占用 + 商品按实置状态 + 记录关单要素；
     * 相关纠纷在案件模块记录，不在订单表重复存储。
     */
    void abnormalClose(CurrentUser admin, long orderId, OrderAdminDto.AbnormalCloseRequest req);
}
