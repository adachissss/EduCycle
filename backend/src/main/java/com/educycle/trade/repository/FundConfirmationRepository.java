package com.educycle.trade.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.infrastructure.persistence.CrudMapper;
import com.educycle.trade.domain.FundConfirmation;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;
import java.util.Optional;

@Mapper
public interface FundConfirmationRepository extends CrudMapper<FundConfirmation> {

    default Optional<FundConfirmation> findByFundIdAndUserId(long fundId, long userId) {
        return Optional.ofNullable(selectOne(Wrappers.lambdaQuery(FundConfirmation.class)
                .eq(FundConfirmation::getFundId, fundId).eq(FundConfirmation::getUserId, userId)));
    }

    default List<FundConfirmation> findByFundId(long fundId) {
        return selectList(Wrappers.lambdaQuery(FundConfirmation.class).eq(FundConfirmation::getFundId, fundId));
    }

    default boolean existsByFundIdAndUserIdAndState(long fundId, long userId, String state) {
        return exists(Wrappers.lambdaQuery(FundConfirmation.class)
                .eq(FundConfirmation::getFundId, fundId).eq(FundConfirmation::getUserId, userId)
                .eq(FundConfirmation::getState, state));
    }

    default void deleteAllByFundId(long fundId) {
        delete(Wrappers.lambdaQuery(FundConfirmation.class).eq(FundConfirmation::getFundId, fundId));
    }

    default List<FundConfirmation> findByFundIdIn(List<Long> fundIds) {
        return fundIds.isEmpty() ? List.of()
                : selectList(Wrappers.lambdaQuery(FundConfirmation.class).in(FundConfirmation::getFundId, fundIds));
    }
}
