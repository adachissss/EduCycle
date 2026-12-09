package com.educycle.catalog.service;

import com.educycle.catalog.dto.AdminItemDto;
import com.educycle.infrastructure.web.PageResponse;
import org.springframework.data.domain.Pageable;

/** 后台商品查询与审核（03 §2.2，REVIEWER 或 ADMIN）。 */
public interface AdminItemService {

    /** 后台商品查询：含草稿与驳回；reviewStatus/availability 缺省不过滤。 */
    PageResponse<AdminItemDto.ListItem> list(String reviewStatus, String availability,
                                             Long categoryId, String keyword, Pageable pageable);

    /** 后台详情：学生端字段 + 物主账号 + 审核信息 + 关联订单数（05 前恒 0）。 */
    AdminItemDto.Detail detail(long itemId);

    /** 审核通过（03 §2.2）：首次通过写 published_at；通知物主；记审计。 */
    void approve(long itemId, long adminId);

    /** 审核驳回（03 §2.2）：reason 必填；驳回即下架；通知物主；记审计。 */
    void reject(long itemId, String reason, long adminId);

    /** 违规下架（03 §2.2）：仅 AVAILABLE 可下架；占用中/租出中走案件处理；记审计。 */
    void takedown(long itemId, String reason, long adminId);
}
