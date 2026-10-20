package com.educycle.governance.repository;

import com.educycle.governance.domain.Sanction;
import com.educycle.governance.domain.SanctionStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface SanctionRepository extends JpaRepository<Sanction, Long> {

    List<Sanction> findByUserIdOrderByEffectiveAtDescIdDesc(long userId);

    List<Sanction> findByStatus(SanctionStatus status);

    /** sanction-expire 任务：ACTIVE 且已过 expires_at。 */
    List<Sanction> findByStatusAndExpiresAtIsNotNullAndExpiresAtLessThanEqual(SanctionStatus status, Instant now);

    /** 后台列表（status/userId 可选过滤）。 */
    @Query("select s from Sanction s where "
            + "(:status is null or s.status = :status) "
            + "and (:userId is null or s.userId = :userId) "
            + "order by s.createdAt desc, s.id desc")
    Page<Sanction> adminPage(@Param("status") SanctionStatus status, @Param("userId") Long userId,
                             Pageable pageable);

    List<Sanction> findByCaseIdOrderByCreatedAtAscIdAsc(long caseId);
}
