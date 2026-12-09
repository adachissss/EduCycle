package com.educycle.reporting.service;

import com.educycle.infrastructure.web.PageQuery;
import com.educycle.reporting.dto.ReviewDto;

/** 后台评价治理（09 §2.2）：列表、隐藏（含原因）、恢复；均记审计。 */
public interface AdminReviewService {

    ReviewDto.AdminReviewPage listPage(String status, PageQuery query);

    String hide(long actorId, long reviewId, String reason);

    String show(long actorId, long reviewId);
}
