package com.educycle.account.repository;

import com.educycle.account.domain.CampusVerification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CampusVerificationRepository extends JpaRepository<CampusVerification, Long> {

    Optional<CampusVerification> findByUserId(Long userId);

    boolean existsByProofFileId(Long proofFileId);

    boolean existsByProofFileIdAndUserId(Long proofFileId, Long userId);

    /** 待审列表（02 §2.4），join 展示用户名与昵称。 */
    @Query("select v from CampusVerification v where v.status = :status order by v.submittedAt asc")
    Page<CampusVerification> findByStatusPage(@Param("status") CampusVerification.Status status,
                                              Pageable pageable);
}
