package com.educycle.trade.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.infrastructure.persistence.CrudMapper;
import com.educycle.trade.domain.FundRecord;
import com.educycle.trade.domain.FundType;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface FundRecordRepository extends CrudMapper<FundRecord> {

    default List<FundRecord> findByOrderIdOrderByCreatedAtAscIdAsc(long orderId) {
        return selectList(Wrappers.lambdaQuery(FundRecord.class).eq(FundRecord::getOrderId, orderId)
                .orderByAsc(FundRecord::getCreatedAt).orderByAsc(FundRecord::getId));
    }

    default List<FundRecord> findDeposit(long orderId) {
        return selectList(Wrappers.lambdaQuery(FundRecord.class).eq(FundRecord::getOrderId, orderId)
                .eq(FundRecord::getFundType, FundType.DEPOSIT));
    }

    default List<FundRecord> findByOrderIdAndDisputedTrue(long orderId) {
        return selectList(Wrappers.lambdaQuery(FundRecord.class).eq(FundRecord::getOrderId, orderId)
                .eq(FundRecord::getDisputed, true));
    }

    default long countByOrderId(long orderId) {
        return selectCount(Wrappers.lambdaQuery(FundRecord.class).eq(FundRecord::getOrderId, orderId));
    }
}
