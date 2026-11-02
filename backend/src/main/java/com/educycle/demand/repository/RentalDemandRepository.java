package com.educycle.demand.repository;

import com.educycle.demand.domain.DemandStatus;
import com.educycle.demand.domain.RentalDemand;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface RentalDemandRepository extends JpaRepository<RentalDemand, Long> {

    /** 学生端列表（08 §2.1）：仅 ACTIVE 且未过期；品类/关键词过滤，按发布倒序。 */
    @Query(value =
            "select d.id from rental_demand d " +
            "where d.status = 'ACTIVE' and d.expires_at > now() " +
            "and (cast(:categoryId as bigint) is null or d.category_id = :categoryId) " +
            "and (cast(:keyword as varchar) is null " +
            "     or d.title ilike '%' || cast(:keyword as varchar) || '%' " +
            "     or d.purpose ilike '%' || cast(:keyword as varchar) || '%') " +
            "order by d.created_at desc, d.id desc", nativeQuery = true)
    Page<Long> listPage(@Param("categoryId") Long categoryId, @Param("keyword") String keyword,
                        Pageable pageable);

    /** 公开主页：某发布者 ACTIVE 且未过期的求租。 */
    @Query("select d from RentalDemand d where d.publisherId = :publisherId "
            + "and d.status = com.educycle.demand.domain.DemandStatus.ACTIVE "
            + "and d.expiresAt > :now order by d.createdAt desc, d.id desc")
    Page<RentalDemand> publicByPublisher(@Param("publisherId") long publisherId,
                                         @Param("now") Instant now,
                                         Pageable pageable);

    /** 我的需求（08 §2.1）：status 为 null 表示全部。 */
    @Query("select d from RentalDemand d where d.publisherId = :me " +
            "and (:status is null or d.status = :status) " +
            "order by d.updatedAt desc, d.id desc")
    Page<RentalDemand> publisherPage(@Param("me") long me, @Param("status") DemandStatus status,
                                     Pageable pageable);

    /** 后台列表（08 §2.2）：含驳回原因。 */
    @Query("select d from RentalDemand d where (:status is null or d.status = :status) " +
            "order by d.updatedAt desc, d.id desc")
    Page<RentalDemand> adminPage(@Param("status") DemandStatus status, Pageable pageable);

    /** 定时任务：已过期的 ACTIVE 需求。 */
    List<RentalDemand> findByStatusAndExpiresAtBefore(DemandStatus status, Instant now);

    long countByStatus(DemandStatus status);
}
