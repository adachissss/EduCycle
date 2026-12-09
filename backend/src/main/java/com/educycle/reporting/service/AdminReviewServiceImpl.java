package com.educycle.reporting.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.infrastructure.audit.AuditActions;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.reporting.domain.Review;
import com.educycle.reporting.domain.ReviewStatus;
import com.educycle.reporting.dto.ReviewDto;
import com.educycle.reporting.repository.ReviewRepository;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.repository.TradeOrderRepository;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** {@link AdminReviewService} 的默认实现。 */
@Service("adminReviewService")
public class AdminReviewServiceImpl implements AdminReviewService {

    private final ReviewRepository reviewRepository;
    private final TradeOrderRepository orderRepository;
    private final AppUserRepository userRepository;
    private final AuditService auditService;

    public AdminReviewServiceImpl(ReviewRepository reviewRepository,
                              TradeOrderRepository orderRepository,
                              AppUserRepository userRepository,
                              AuditService auditService) {
        this.reviewRepository = reviewRepository;
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.auditService = auditService;
    }

    @Override
    @Transactional(readOnly = true)
    public ReviewDto.AdminReviewPage listPage(String status, PageQuery query) {
        ReviewStatus parsed = status == null || status.isBlank() ? null
                : ReviewStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
        Page<Review> page = reviewRepository.adminPage(parsed, query.toPageable());
        List<ReviewDto.AdminListItem> items = new ArrayList<>();
        for (Review r : page.getContent()) {
            String orderNo = orderRepository.findById(r.getOrderId())
                    .map(TradeOrder::getOrderNo).orElse("");
            items.add(new ReviewDto.AdminListItem(
                    String.valueOf(r.getId()), String.valueOf(r.getOrderId()), orderNo,
                    nickname(r.getReviewerId()), nickname(r.getTargetId()),
                    r.getScore(), r.getContent(), r.getStatus().name(), r.getCreatedAt()));
        }
        return new ReviewDto.AdminReviewPage(items, page.getNumber(), page.getSize(),
                page.getTotalElements());
    }

    @Override
    @Transactional
    public String hide(long actorId, long reviewId, String reason) {
        Review review = requireVisible(reviewId);
        review.setStatus(ReviewStatus.HIDDEN);
        reviewRepository.save(review);
        auditService.record(actorId, AuditActions.REVIEW_HIDE, "review", reviewId, reason, null);
        return review.getStatus().name();
    }

    @Override
    @Transactional
    public String show(long actorId, long reviewId) {
        Review review = requireHidden(reviewId);
        review.setStatus(ReviewStatus.VISIBLE);
        reviewRepository.save(review);
        auditService.record(actorId, AuditActions.REVIEW_SHOW, "review", reviewId);
        return review.getStatus().name();
    }

    private Review requireVisible(long reviewId) {
        Review review = require(reviewId);
        if (review.getStatus() != ReviewStatus.VISIBLE) {
            throw new BizException(ErrorCode.CONFLICT, "评价已处于隐藏状态");
        }
        return review;
    }

    private Review requireHidden(long reviewId) {
        Review review = require(reviewId);
        if (review.getStatus() != ReviewStatus.HIDDEN) {
            throw new BizException(ErrorCode.CONFLICT, "评价未处于隐藏状态");
        }
        return review;
    }

    private Review require(long reviewId) {
        return reviewRepository.findById(reviewId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "评价不存在"));
    }

    private String nickname(long userId) {
        return userRepository.findById(userId).map(AppUser::getNickname).orElse("");
    }
}
