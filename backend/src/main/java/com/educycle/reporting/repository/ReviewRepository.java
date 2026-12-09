package com.educycle.reporting.repository;

import com.educycle.infrastructure.persistence.CrudMapper;
import com.educycle.reporting.domain.Review;
import com.educycle.reporting.domain.ReviewStatus;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

@Mapper
public interface ReviewRepository extends CrudMapper<Review> {

    @Select("SELECT EXISTS (SELECT 1 FROM review WHERE order_id = #{orderId} AND reviewer_id = #{reviewerId})")
    boolean existsByOrderIdAndReviewerId(@Param("orderId") long orderId, @Param("reviewerId") long reviewerId);

    @Select("SELECT COUNT(*) FROM review WHERE target_id = #{targetId} AND status = #{status}")
    long countByTargetIdAndStatus(@Param("targetId") long targetId, @Param("status") ReviewStatus status);

    @Select("SELECT AVG(score) FROM review WHERE target_id = #{targetId} AND status = #{status}")
    Double avgScoreByTargetIdAndStatus(@Param("targetId") long targetId, @Param("status") ReviewStatus status);

    default Page<Review> visibleByOrderId(long orderId, Pageable page) {
        return reviews(orderId, null, ReviewStatus.VISIBLE, page);
    }

    default Page<Review> orderByOrderId(long orderId, Pageable page) {
        return reviews(orderId, null, null, page);
    }

    default Page<Review> publicPage(long userId, Pageable page) {
        return reviews(null, userId, ReviewStatus.VISIBLE, page);
    }

    default Page<Review> adminPage(ReviewStatus status, Pageable page) {
        return reviews(null, null, status, page);
    }

    private Page<Review> reviews(Long orderId, Long targetId, ReviewStatus status, Pageable page) {
        return PageableExecutionUtils.getPage(reviewRows(orderId, targetId, status, page), page,
                () -> countReviews(orderId, targetId, status));
    }

    List<Review> reviewRows(@Param("orderId") Long orderId, @Param("targetId") Long targetId,
                            @Param("status") ReviewStatus status, @Param("page") Pageable page);

    long countReviews(@Param("orderId") Long orderId, @Param("targetId") Long targetId,
                      @Param("status") ReviewStatus status);
}
