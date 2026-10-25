package com.educycle.trade.repository;

import com.educycle.trade.domain.OrderStage;
import com.educycle.trade.domain.OrderType;
import com.educycle.trade.domain.TradeOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface TradeOrderRepository extends JpaRepository<TradeOrder, Long> {

    /** 悲观锁读取（05 §4.1 全局锁顺序：先订单行、后商品行）。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from TradeOrder o where o.id = :id")
    Optional<TradeOrder> lockById(@Param("id") long id);

    Optional<TradeOrder> findByBuyerIdAndIdempotencyKey(long buyerId, String idempotencyKey);

    long countByBuyerIdAndStage(long buyerId, OrderStage stage);

    boolean existsByItemIdAndStageNotIn(long itemId, List<OrderStage> stages);

    /** 后台订单查询（05 §3.7）。 */
    @Query("select o from TradeOrder o where "
            + "(:stage is null or o.stage = :stage) "
            + "and (:orderType is null or o.orderType = :orderType) "
            + "and (:dispute is null or o.disputeFlag = :dispute) "
            + "and (:buyerId is null or o.buyerId = :buyerId) "
            + "and (:ownerId is null or o.ownerId = :ownerId) "
            + "and o.createdAt >= :from "
            + "and o.createdAt <= :to")
    Page<TradeOrder> adminPage(@Param("stage") OrderStage stage, @Param("orderType") OrderType orderType,
                               @Param("dispute") Boolean dispute, @Param("buyerId") Long buyerId,
                               @Param("ownerId") Long ownerId, @Param("from") Instant from,
                               @Param("to") Instant to, Pageable pageable);

    /** 学生端订单列表：tab 映射 buyer/owner + 可选类型与阶段过滤。 */
    @Query("select o from TradeOrder o where "
            + "(:asBuyer = true and o.buyerId = :userId or :asBuyer = false and o.ownerId = :userId) "
            + "and (:orderType is null or o.orderType = :orderType) "
            + "and (:stage is null or o.stage = :stage)")
    Page<TradeOrder> ownerPage(@Param("asBuyer") boolean asBuyer, @Param("userId") long userId,
                               @Param("orderType") OrderType orderType, @Param("stage") OrderStage stage,
                               Pageable pageable);

    /** 超时扫描：到期的 PENDING_RESPONSE（FOR UPDATE SKIP LOCKED，05 §4.1）。 */
    @Query(value = "select * from trade_order where stage = 'PENDING_RESPONSE' and response_deadline_at <= now() "
            + "for update skip locked", nativeQuery = true)
    List<TradeOrder> findExpiredPendingResponse();

    /** 同一买家对同一商品的待确认租赁约定（提交前检查；并发由 uk_order_pending_rental 兜底）。 */
    boolean existsByItemIdAndBuyerIdAndOrderTypeAndStage(long itemId, long buyerId,
                                                         OrderType orderType, OrderStage stage);

    /** 商品会话内的租赁约定记录（按 id 倒序）。 */
    @Query("select o from TradeOrder o where o.sourceConversationId = :cid "
            + "and o.orderType = com.educycle.trade.domain.OrderType.RENTAL "
            + "order by o.id desc")
    Page<TradeOrder> agreementPage(@Param("cid") long cid, Pageable pageable);

    /** 会话内当前待确认租赁约定（每个商品会话至多一份）。 */
    Optional<TradeOrder> findFirstBySourceConversationIdAndOrderTypeAndStage(
            long sourceConversationId, OrderType orderType, OrderStage stage);
}
