package com.educycle.trade.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.infrastructure.persistence.CrudMapper;
import com.educycle.trade.domain.HandoverConfirmation;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface HandoverConfirmationRepository extends CrudMapper<HandoverConfirmation> {

    default boolean existsByHandoverIdAndUserId(long handoverId, long userId) {
        return exists(Wrappers.lambdaQuery(HandoverConfirmation.class)
                .eq(HandoverConfirmation::getHandoverId, handoverId).eq(HandoverConfirmation::getUserId, userId));
    }

    default List<HandoverConfirmation> findByHandoverId(long handoverId) {
        return selectList(Wrappers.lambdaQuery(HandoverConfirmation.class)
                .eq(HandoverConfirmation::getHandoverId, handoverId));
    }

    /** 保留所有修订的确认行，并按原时间线顺序返回。 */
    default List<HandoverConfirmation> findByHandoverIdIn(List<Long> handoverIds) {
        return handoverIds.isEmpty() ? List.of() : selectList(Wrappers.lambdaQuery(HandoverConfirmation.class)
                .in(HandoverConfirmation::getHandoverId, handoverIds)
                .orderByAsc(HandoverConfirmation::getConfirmedAt).orderByAsc(HandoverConfirmation::getId));
    }

    default void deleteAllByHandoverId(long handoverId) {
        delete(Wrappers.lambdaQuery(HandoverConfirmation.class).eq(HandoverConfirmation::getHandoverId, handoverId));
    }
}
