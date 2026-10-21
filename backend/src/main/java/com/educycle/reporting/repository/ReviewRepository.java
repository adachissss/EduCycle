package com.educycle.reporting.repository;

import com.educycle.reporting.domain.Review;
import com.educycle.reporting.domain.ReviewStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReviewRepository extends JpaRepository<Review, Long> {

    boolean existsByOrderIdAndReviewerId(long orderId, long reviewerId);

    /** 用户公开评价总量与均分（仅 VISIBLE）。 */
    long countByTargetIdAndStatus(long targetId, ReviewStatus status);

    @Query("select avg(r.score) from Review r where r.targetId = :targetId and r.status = :status")
    Double avgScoreByTargetIdAndStatus(@Param("targetId") long targetId,
                                       @Param("status") ReviewStatus status);

    /** 订单评价列表——学生端（仅 VISIBLE，隐藏评价对学生端不可见）。 */
    @Query("select r from Review r where r.orderId = :orderId and r.status = 'VISIBLE' order by r.id")
    Page<Review> visibleByOrderId(@Param("orderId") long orderId, Pageable pageable);

    /** 订单评价列表——后台（含 HIDDEN）。 */
    @Query("select r from Review r where r.orderId = :orderId order by r.id")
    Page<Review> orderByOrderId(@Param("orderId") long orderId, Pageable pageable);

    /** 用户公开评价分页（09 §2.1 GET /users/{id}/reviews，仅 VISIBLE，按时间倒序）。 */
    @Query("select r from Review r where r.targetId = :userId and r.status = 'VISIBLE' "
            + "order by r.createdAt desc, r.id desc")
    Page<Review> publicPage(@Param("userId") long userId, Pageable pageable);

    /** 后台评价列表（09 §2.2，status 为 null 表示全部）。 */
    @Query("select r from Review r where (:status is null or r.status = :status) "
            + "order by r.createdAt desc, r.id desc")
    Page<Review> adminPage(@Param("status") ReviewStatus status, Pageable pageable);
}
