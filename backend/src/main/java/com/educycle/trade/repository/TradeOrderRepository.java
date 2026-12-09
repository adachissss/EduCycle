package com.educycle.trade.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.infrastructure.persistence.CrudMapper;
import com.educycle.trade.domain.OrderStage;
import com.educycle.trade.domain.OrderType;
import com.educycle.trade.domain.TradeOrder;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Mapper
public interface TradeOrderRepository extends CrudMapper<TradeOrder> {

    /** 同一写事务，先锁订单，再锁商品；不可用普通快照读代替。 */
    Optional<TradeOrder> lockById(@Param("id") long id);

    default Optional<TradeOrder> findByInitiatorIdAndIdempotencyKey(long initiatorId, String idempotencyKey) {
        return Optional.ofNullable(selectOne(Wrappers.lambdaQuery(TradeOrder.class)
                .eq(TradeOrder::getInitiatorId, initiatorId).eq(TradeOrder::getIdempotencyKey, idempotencyKey)));
    }

    default boolean existsByItemIdAndStageNotIn(long itemId, List<OrderStage> stages) {
        return exists(Wrappers.lambdaQuery(TradeOrder.class).eq(TradeOrder::getItemId, itemId)
                .notIn(!stages.isEmpty(), TradeOrder::getStage, stages));
    }

    record AdminFilter(OrderStage stage, OrderType orderType, Boolean dispute, Long buyerId, Long ownerId,
                       Instant from, Instant to) {}

    default Page<TradeOrder> adminPage(OrderStage stage, OrderType orderType, Boolean dispute, Long buyerId,
                                       Long ownerId, Instant from, Instant to, Pageable pageable) {
        AdminFilter filter = new AdminFilter(stage, orderType, dispute, buyerId, ownerId, from, to);
        return PageableExecutionUtils.getPage(adminRows(filter, pageable), pageable, () -> adminCount(filter));
    }

    List<TradeOrder> adminRows(@Param("f") AdminFilter filter, @Param("page") Pageable pageable);
    long adminCount(@Param("f") AdminFilter filter);

    record OwnerFilter(boolean asBuyer, long userId, OrderType orderType, OrderStage stage) {}

    default Page<TradeOrder> ownerPage(boolean asBuyer, long userId, OrderType orderType, OrderStage stage,
                                       Pageable pageable) {
        OwnerFilter filter = new OwnerFilter(asBuyer, userId, orderType, stage);
        return PageableExecutionUtils.getPage(ownerRows(filter, pageable), pageable, () -> ownerCount(filter));
    }

    List<TradeOrder> ownerRows(@Param("f") OwnerFilter filter, @Param("page") Pageable pageable);
    long ownerCount(@Param("f") OwnerFilter filter);

    /** 只扫描当前未被其他实例锁住的到期订单。 */
    List<TradeOrder> findExpiredPendingResponse();

    default boolean existsBySourceConversationIdAndStage(long sourceConversationId, OrderStage stage) {
        return exists(Wrappers.lambdaQuery(TradeOrder.class).eq(TradeOrder::getSourceConversationId, sourceConversationId)
                .eq(TradeOrder::getStage, stage));
    }

    default Page<TradeOrder> agreementPage(long conversationId, Pageable pageable) {
        return PageableExecutionUtils.getPage(agreementRows(conversationId, pageable), pageable,
                () -> selectCount(Wrappers.lambdaQuery(TradeOrder.class)
                        .eq(TradeOrder::getSourceConversationId, conversationId)));
    }

    List<TradeOrder> agreementRows(@Param("cid") long conversationId, @Param("page") Pageable pageable);

    default Optional<TradeOrder> findFirstBySourceConversationIdAndStage(long sourceConversationId, OrderStage stage) {
        return Optional.ofNullable(selectOne(Wrappers.lambdaQuery(TradeOrder.class)
                .eq(TradeOrder::getSourceConversationId, sourceConversationId).eq(TradeOrder::getStage, stage)
                .last("LIMIT 1")));
    }

    default List<TradeOrder> findActiveBySourceConversationIds(List<Long> conversationIds, List<OrderStage> terminalStages) {
        return conversationIds.isEmpty() ? List.of() : selectList(Wrappers.lambdaQuery(TradeOrder.class)
                .in(TradeOrder::getSourceConversationId, conversationIds)
                .notIn(!terminalStages.isEmpty(), TradeOrder::getStage, terminalStages));
    }
}
