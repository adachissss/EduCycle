package com.educycle.governance.service;

import com.educycle.governance.dto.AppealDto;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;

/**
 * 申诉（06 §2.1/§2.2）：72h 窗口内每笔处罚一次；复核维持/减轻/撤销。
 */
public interface AppealService {

    /** 申诉：仅被处罚本人；每笔一次；effective_at + appeal-window 内。 */
    AppealDto.SubmitResponse submit(long me, long sanctionId, AppealDto.SubmitRequest req);

    /** 申诉列表（含逾期标记：PENDING 且过复核目标时间）。 */
    PageResponse<AppealDto.AdminListItem> adminList(String status, PageQuery query);

    /** 复核：UPHOLDED 维持 / REDUCED 减轻 / REVERSED 撤销（含账号状态恢复）。 */
    void review(long adminId, long appealId, AppealDto.ReviewRequest req);

    /** 距申诉截止不足 24h 且未申诉的 ACTIVE 处罚 → 提醒（通知按事件键去重）。 */
    int remindDeadlines();
}
