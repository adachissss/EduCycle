package com.educycle.governance.repository;

import com.educycle.governance.domain.Appeal;
import com.educycle.governance.domain.AppealStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface AppealRepository extends JpaRepository<Appeal, Long> {

    Optional<Appeal> findBySanctionId(long sanctionId);

    @Query("select a from Appeal a where (:status is null or a.status = :status) "
            + "order by a.submittedAt asc, a.id asc")
    Page<Appeal> adminPage(@Param("status") AppealStatus status, Pageable pageable);
}
