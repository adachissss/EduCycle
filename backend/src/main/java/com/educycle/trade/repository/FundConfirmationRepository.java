package com.educycle.trade.repository;

import com.educycle.trade.domain.FundConfirmation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface FundConfirmationRepository extends JpaRepository<FundConfirmation, Long> {

    Optional<FundConfirmation> findByFundIdAndUserId(long fundId, long userId);

    List<FundConfirmation> findByFundId(long fundId);

    boolean existsByFundIdAndUserIdAndState(long fundId, long userId, String state);

    void deleteAllByFundId(long fundId);

    @Query("select c from FundConfirmation c where c.fundId in :fundIds")
    List<FundConfirmation> findByFundIdIn(@Param("fundIds") List<Long> fundIds);
}
