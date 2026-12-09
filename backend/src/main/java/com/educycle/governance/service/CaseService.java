package com.educycle.governance.service;

import com.educycle.governance.dto.CaseDto;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.trade.domain.TradeOrder;

/** 案件（06 §2.1/§2.2）：举报 / 纠纷 + 后台处置。 */
public interface CaseService {

    /** 举报 / 发起纠纷：限流 5 次/天；DISPUTE 必须订单参与者。 */
    CaseDto.CreateResponse create(long me, CaseDto.CreateRequest req);

    /** 我的案件：REPORTED 我发起的 / INVOLVED 涉及我的。 */
    PageResponse<CaseDto.ListItem> mine(long me, String tab, PageQuery query);

    /** 案件详情：发起人 / 被举报人 / 订单参与者 / 后台。 */
    CaseDto.DetailResponse detail(long viewerId, long caseId, boolean backend);

    /** 案件列表（含证据计数）。 */
    PageResponse<CaseDto.AdminListItem> adminList(String kind, String status, String reasonType, PageQuery query);

    /** 案件详情：学生端字段 + 证据 + 关联处罚/申诉 + 订单事件流；查看证据记审计。 */
    CaseDto.AdminDetailResponse adminDetail(long adminId, long caseId);

    /**
     * 处置：OPEN/PROCESSING → PROCESSING/RESOLVED/DISMISSED；
     * 结案重算订单 dispute_flag（无未决案件且无款项异议 → false）+ 事件 + 通知双方。
     */
    void process(long adminId, long caseId, String statusName, String result);

    /** dispute_flag 重算：存在未决纠纷案件或有争议款项 → true，否则 false（款项 resolve 亦调用）。 */
    void recomputeOrderDisputeFlag(TradeOrder order);
}
