package com.educycle.reporting.service;

import com.educycle.infrastructure.web.PageQuery;
import com.educycle.reporting.dto.ReviewDto;

/**
 * 评价（09 §2.1）：完成订单双方互评，每人每单一次、对象只能是对方；
 * 订单评价仅参与者与后台可见；用户公开评价仅 VISIBLE。
 */
public interface ReviewService {

    ReviewDto.CreateResponse create(long me, long orderId, ReviewDto.CreateRequest req);

    ReviewDto.OrderReviewPage orderPage(long viewerId, long orderId, PageQuery query);

    ReviewDto.PublicReviewPage publicPage(long userId, PageQuery query);
}
