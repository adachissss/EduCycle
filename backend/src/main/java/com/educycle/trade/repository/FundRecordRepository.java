package com.educycle.trade.repository;

import com.educycle.trade.domain.FundRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface FundRecordRepository extends JpaRepository<FundRecord, Long> {

    List<FundRecord> findByOrderIdOrderByCreatedAtAscIdAsc(long orderId);

    @Query("select f from FundRecord f where f.orderId = :orderId and f.fundType = 'DEPOSIT'")
    List<FundRecord> findDeposit(@Param("orderId") long orderId);

    List<FundRecord> findByOrderIdAndDisputedTrue(long orderId);

    long countByOrderId(long orderId);
}
