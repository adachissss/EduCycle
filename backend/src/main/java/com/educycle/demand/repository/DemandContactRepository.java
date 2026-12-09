package com.educycle.demand.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.demand.domain.DemandContact;
import com.educycle.demand.domain.DemandContactStatus;
import com.educycle.infrastructure.persistence.CrudMapper;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;
import java.util.Optional;

@Mapper
public interface DemandContactRepository extends CrudMapper<DemandContact> {

    default Optional<DemandContact> findByDemandIdAndOwnerId(long demandId, long ownerId) {
        return Optional.ofNullable(selectOne(Wrappers.<DemandContact>lambdaQuery()
                .eq(DemandContact::getDemandId, demandId).eq(DemandContact::getOwnerId, ownerId)));
    }

    default Optional<DemandContact> findByConversationId(long conversationId) {
        return Optional.ofNullable(selectOne(Wrappers.<DemandContact>lambdaQuery()
                .eq(DemandContact::getConversationId, conversationId)));
    }

    default List<DemandContact> findByDemandIdOrderByCreatedAtDesc(long demandId) {
        return selectList(Wrappers.<DemandContact>lambdaQuery().eq(DemandContact::getDemandId, demandId)
                .orderByDesc(DemandContact::getCreatedAt));
    }

    default List<DemandContact> findByDemandIdAndOwnerIdNot(long demandId, long ownerId) {
        return selectList(Wrappers.<DemandContact>lambdaQuery().eq(DemandContact::getDemandId, demandId)
                .ne(DemandContact::getOwnerId, ownerId));
    }

    default List<DemandContact> findByDemandIdAndStatus(long demandId, DemandContactStatus status) {
        return selectList(Wrappers.<DemandContact>lambdaQuery().eq(DemandContact::getDemandId, demandId)
                .eq(DemandContact::getStatus, status));
    }
}
