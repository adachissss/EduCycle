package com.educycle.trade.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.infrastructure.persistence.CrudMapper;
import com.educycle.trade.domain.HandoverKind;
import com.educycle.trade.domain.HandoverRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Optional;

@Mapper
public interface HandoverRecordRepository extends CrudMapper<HandoverRecord> {

    default Optional<HandoverRecord> findLatestByOrderAndKind(long orderId, HandoverKind kind) {
        return Optional.ofNullable(selectOne(Wrappers.lambdaQuery(HandoverRecord.class)
                .eq(HandoverRecord::getOrderId, orderId).eq(HandoverRecord::getKind, kind)
                .orderByDesc(HandoverRecord::getRevision).orderByDesc(HandoverRecord::getId).last("LIMIT 1")));
    }

    default Optional<HandoverRecord> findByOrderKindRevision(long orderId, HandoverKind kind, int revision) {
        return Optional.ofNullable(selectOne(Wrappers.lambdaQuery(HandoverRecord.class)
                .eq(HandoverRecord::getOrderId, orderId).eq(HandoverRecord::getKind, kind)
                .eq(HandoverRecord::getRevision, revision)));
    }

    List<HandoverRecord> findLatestPerKind(@Param("orderId") long orderId);

    default List<HandoverRecord> findByOrderIdAsc(long orderId) {
        return selectList(Wrappers.lambdaQuery(HandoverRecord.class).eq(HandoverRecord::getOrderId, orderId)
                .orderByAsc(HandoverRecord::getCreatedAt).orderByAsc(HandoverRecord::getId));
    }

    default long countByOrderId(long orderId) {
        return selectCount(Wrappers.lambdaQuery(HandoverRecord.class).eq(HandoverRecord::getOrderId, orderId));
    }

    List<Long> findOrderIdsByIds(@Param("ids") List<Long> ids);
}
