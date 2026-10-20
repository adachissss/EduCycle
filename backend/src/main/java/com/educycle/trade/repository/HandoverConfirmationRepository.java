package com.educycle.trade.repository;

import com.educycle.trade.domain.HandoverConfirmation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface HandoverConfirmationRepository extends JpaRepository<HandoverConfirmation, Long> {

    boolean existsByHandoverIdAndUserId(long handoverId, long userId);

    List<HandoverConfirmation> findByHandoverId(long handoverId);

    /** 确认行永不删除（05 §3.5）；撤销修订时保留。 */
    @Query("select c from HandoverConfirmation c where c.handoverId in :handoverIds order by c.confirmedAt, c.id")
    List<HandoverConfirmation> findByHandoverIdIn(@Param("handoverIds") List<Long> handoverIds);

    void deleteAllByHandoverId(long handoverId);
}
