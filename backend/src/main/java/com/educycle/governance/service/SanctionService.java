package com.educycle.governance.service;

import com.educycle.governance.dto.SanctionDto;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;

import java.util.List;

/**
 * 处罚（06 §2.2）：级别矩阵校验、生效效果（下架/账号状态）、撤销、到期。
 * 一条 sanction = 一个限制类型；一次处置可产生多条。
 */
public interface SanctionService {

    /** 我的处罚：active + 30 天内非生效。 */
    SanctionDto.MeResponse me(long me);

    /** 后台处罚列表。 */
    PageResponse<SanctionDto.AdminListItem> adminList(String status, Long userId, PageQuery query);

    /**
     * 对案件相关用户处罚：级别矩阵 + 期限校验；
     * ITEM_TAKEDOWN 批量下架、ACCOUNT_SUSPENDED 改账号状态（同事务）。
     */
    List<Long> issue(long adminId, long caseId, String levelName, List<String> types,
                     String reason, Integer durationDays);

    /** 撤销：ACTIVE → LIFTED，同事务重算账号状态。 */
    void lift(long adminId, long sanctionId, String reason);

    /** ACTIVE 且过 expires_at → EXPIRED；按用户重算账号状态。 */
    int expireNow();
}
