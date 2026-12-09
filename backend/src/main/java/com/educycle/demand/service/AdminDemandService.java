package com.educycle.demand.service;

import com.educycle.demand.dto.DemandDto;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;

/** 后台求租审核（08 §2.2）：通过/驳回（退回草稿）/关闭，均记审计并通知发布者。 */
public interface AdminDemandService {

    PageResponse<DemandDto.AdminListItem> listPage(String status, PageQuery query);

    /** 审核详情（09 §3.6 Drawer）：全量字段 + 审核信息，不限状态。 */
    DemandDto.AdminDetailResponse detail(long demandId);

    String approve(long actorId, long demandId);

    String reject(long actorId, long demandId, String reason);

    /** 管理员关闭（违规/过期未清）：非终态均可。 */
    String close(long actorId, long demandId, String reason);
}
