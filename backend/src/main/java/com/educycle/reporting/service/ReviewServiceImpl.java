package com.educycle.reporting.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.reporting.domain.Review;
import com.educycle.reporting.domain.ReviewStatus;
import com.educycle.reporting.dto.ReviewDto;
import com.educycle.reporting.repository.ReviewRepository;
import com.educycle.trade.domain.OrderStage;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.repository.TradeOrderRepository;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/** {@link ReviewService} 的默认实现。 */
@Service("reviewService")
public class ReviewServiceImpl implements ReviewService {

    private final ReviewRepository reviewRepository;
    private final TradeOrderRepository orderRepository;
    private final AppUserRepository userRepository;
    private final com.educycle.governance.service.UserCapabilityService capabilityService;

    public ReviewServiceImpl(ReviewRepository reviewRepository,
                         TradeOrderRepository orderRepository,
                         AppUserRepository userRepository,
                         com.educycle.governance.service.UserCapabilityService capabilityService) {
        this.reviewRepository = reviewRepository;
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.capabilityService = capabilityService;
    }

    @Override
    @Transactional
    public ReviewDto.CreateResponse create(long me, long orderId, ReviewDto.CreateRequest req) {
        TradeOrder order = requireOrder(orderId);
        if (order.getStage() != OrderStage.COMPLETED) {
            throw new BizException(ErrorCode.CONFLICT, "订单未完成，不能评价");
        }
        if (!order.isParticipant(me)) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅订单参与者可评价");
        }
        AppUser user = userRepository.findById(me)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
        capabilityService.requireEvaluable(user);
        long targetId = order.getBuyerId().equals(me) ? order.getOwnerId() : order.getBuyerId();
        if (reviewRepository.existsByOrderIdAndReviewerId(orderId, me)) {
            throw new BizException(ErrorCode.CONFLICT, "每单只能评价一次");
        }
        Review review = new Review();
        review.setOrderId(orderId);
        review.setReviewerId(me);
        review.setTargetId(targetId);
        review.setScore(req.score());
        review.setContent(req.content() == null ? "" : req.content().trim());
        return toCreateResponse(reviewRepository.saveAndFlush(review));
    }

    @Override
    @Transactional(readOnly = true)
    public ReviewDto.OrderReviewPage orderPage(long viewerId, long orderId, PageQuery query) {
        TradeOrder order = requireOrder(orderId);
        boolean backend = userRepository.findById(viewerId)
                .map(u -> u.getRole().isBackend()).orElse(false);
        if (!order.isParticipant(viewerId) && !backend) {
            throw new BizException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        // 学生端隐藏评价不可见；后台可见全部状态
        Page<Review> page = backend
                ? reviewRepository.orderByOrderId(orderId, query.toPageable())
                : reviewRepository.visibleByOrderId(orderId, query.toPageable());
        List<ReviewDto.OrderReviewItem> items = new ArrayList<>();
        for (Review r : page.getContent()) {
            items.add(new ReviewDto.OrderReviewItem(
                    String.valueOf(r.getId()), nickname(r.getReviewerId()),
                    r.getScore(), r.getContent(), r.getStatus().name(), r.getCreatedAt()));
        }
        return new ReviewDto.OrderReviewPage(items, page.getNumber(), page.getSize(),
                page.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public ReviewDto.PublicReviewPage publicPage(long userId, PageQuery query) {
        if (userRepository.findById(userId).isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        long count = reviewRepository.countByTargetIdAndStatus(userId, ReviewStatus.VISIBLE);
        Double avg = reviewRepository.avgScoreByTargetIdAndStatus(userId, ReviewStatus.VISIBLE);
        Page<Review> page = reviewRepository.publicPage(userId, query.toPageable());
        List<ReviewDto.PublicReviewItem> items = new ArrayList<>();
        for (Review r : page.getContent()) {
            String orderType = orderRepository.findById(r.getOrderId())
                    .map(o -> o.getOrderType().name())
                    .orElse(null);
            items.add(new ReviewDto.PublicReviewItem(r.getScore(), r.getContent(),
                    r.getCreatedAt(), orderType));
        }
        return new ReviewDto.PublicReviewPage(items, avg == null ? 0.0 : avg, count,
                page.getNumber(), page.getSize());
    }

    private TradeOrder requireOrder(long orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "订单不存在"));
    }

    private ReviewDto.CreateResponse toCreateResponse(Review r) {
        return new ReviewDto.CreateResponse(String.valueOf(r.getId()),
                String.valueOf(r.getOrderId()),
                String.valueOf(r.getReviewerId()), String.valueOf(r.getTargetId()),
                r.getScore(), r.getContent(), r.getStatus().name(), r.getCreatedAt());
    }

    private String nickname(long userId) {
        return userRepository.findById(userId).map(AppUser::getNickname).orElse("");
    }
}
