package com.educycle.ledger.repository;

import com.educycle.ledger.domain.ServiceLedger;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

public interface ServiceLedgerRepository extends JpaRepository<ServiceLedger, Long> {

    boolean existsByFundId(Long fundId);

    List<ServiceLedger> findByOrderId(long orderId);

    // ---- 服务收支台账（07 §2.1）：含三方昵称与演示标记 ----

    @Query(value =
            "select l.id as id, l.item_name as itemName, l.direction as direction, " +
            "l.amount_cents as amountCents, o.order_no as orderNo, l.fund_id as fundId, " +
            "l.evidence_file_id as evidenceFileId, l.note as note, l.created_at as createdAt, " +
            "p.nickname as providerNickname, r.nickname as payeeNickname, c.nickname as confirmedByNickname, " +
            "(p.is_demo or r.is_demo or c.is_demo) as demoFlag " +
            "from service_ledger l " +
            "join app_user p on p.id = l.provider_id " +
            "join app_user r on r.id = l.payee_id " +
            "join app_user c on c.id = l.confirmed_by " +
            "left join trade_order o on o.id = l.order_id " +
            "where l.created_at >= :from and l.created_at < :to " +
            "and (:direction is null or l.direction = :direction) " +
            "order by l.created_at desc, l.id desc",
            countQuery =
            "select count(*) from service_ledger l " +
            "where l.created_at >= :from and l.created_at < :to " +
            "and (:direction is null or l.direction = :direction)",
            nativeQuery = true)
    Page<ServiceRow> servicePage(@Param("from") Instant from, @Param("to") Instant to,
                                 @Param("direction") String direction, Pageable pageable);

    // ---- 线下款项台账（07 §2.1）：核对货款/租金/押金/服务费真实确认情况 ----

    @Query(value =
            "select f.id as fundId, o.order_no as orderNo, f.fund_type as fundType, " +
            "f.amount_cents as amountCents, f.settlement as settlement, f.due_context as dueContext, " +
            "f.note as note, p.nickname as payerNickname, r.nickname as payeeNickname, " +
            "(p.is_demo or r.is_demo) as demoFlag, dcl.updated_at as payerDeclaredAt, " +
            "conf.updated_at as payeeConfirmedAt " +
            "from fund_record f " +
            "join trade_order o on o.id = f.order_id " +
            "join app_user p on p.id = f.payer_id " +
            "join app_user r on r.id = f.payee_id " +
            "left join fund_confirmation dcl on dcl.fund_id = f.id and dcl.user_id = f.payer_id " +
            "and dcl.state = 'DECLARED' " +
            "left join fund_confirmation conf on conf.fund_id = f.id and conf.user_id = f.payee_id " +
            "and conf.state = 'CONFIRMED' " +
            "where f.created_at >= :from and f.created_at < :to " +
            "and (:fundType is null or f.fund_type = :fundType) " +
            "and (:orderNo is null or o.order_no = :orderNo) " +
            "and (:settlement is null or f.settlement = :settlement) " +
            "and (:confirmed = false or (dcl.id is not null and conf.id is not null)) " +
            "order by f.created_at desc, f.id desc",
            countQuery =
            "select count(*) from fund_record f " +
            "join trade_order o on o.id = f.order_id " +
            "where f.created_at >= :from and f.created_at < :to " +
            "and (:fundType is null or f.fund_type = :fundType) " +
            "and (:orderNo is null or o.order_no = :orderNo) " +
            "and (:settlement is null or f.settlement = :settlement) " +
            "and (:confirmed = false or (exists (select 1 from fund_confirmation dcl " +
            "    where dcl.fund_id = f.id and dcl.user_id = f.payer_id and dcl.state = 'DECLARED') " +
            "and exists (select 1 from fund_confirmation conf " +
            "    where conf.fund_id = f.id and conf.user_id = f.payee_id and conf.state = 'CONFIRMED')))",
            nativeQuery = true)
    Page<FundRow> fundsPage(@Param("from") Instant from, @Param("to") Instant to,
                            @Param("fundType") String fundType, @Param("orderNo") String orderNo,
                            @Param("settlement") String settlement, @Param("confirmed") boolean confirmed,
                            Pageable pageable);

    // ---- 订单台账导出（07 §2.2）：金额各自分列，不合并求和 ----

    @Query(value =
            "select o.order_no as orderNo, o.order_type as orderType, o.stage as stage, " +
            "o.created_at as createdAt, o.completed_at as completedAt, " +
            "b.nickname as buyerNickname, w.nickname as ownerNickname, " +
            "case when o.order_type = 'SALE' then o.unit_price_cents else o.base_rent_cents end " +
            "as tradeAmountCents, o.deposit_cents as depositCents, " +
            "coalesce(sf.total, 0) as serviceFeeCents, (b.is_demo or w.is_demo) as demoFlag " +
            "from trade_order o " +
            "join app_user b on b.id = o.buyer_id " +
            "join app_user w on w.id = o.owner_id " +
            "left join lateral (select sum(f.amount_cents) as total from fund_record f " +
            "    where f.order_id = o.id and f.fund_type = 'SERVICE_FEE') sf on true " +
            "where o.created_at >= :from and o.created_at < :to " +
            "and (:orderType is null or o.order_type = :orderType) " +
            "and (:stage is null or o.stage = :stage) " +
            "order by o.created_at desc, o.id desc",
            countQuery =
            "select count(*) from trade_order o " +
            "where o.created_at >= :from and o.created_at < :to " +
            "and (:orderType is null or o.order_type = :orderType) " +
            "and (:stage is null or o.stage = :stage)",
            nativeQuery = true)
    Page<OrderRow> ordersPage(@Param("from") Instant from, @Param("to") Instant to,
                              @Param("orderType") String orderType, @Param("stage") String stage,
                              Pageable pageable);

    /** 统计口径（09 §3.3）：区间内平台服务收支合计（分）。 */
    @Query(value =
            "select coalesce(sum(case when direction = 'INCOME' then amount_cents else 0 end), 0), " +
            "coalesce(sum(case when direction = 'EXPENSE' then amount_cents else 0 end), 0) " +
            "from service_ledger where created_at >= :from and created_at < :to", nativeQuery = true)
    List<Long> sumByDirection(@Param("from") Instant from, @Param("to") Instant to);

    interface DemoRow {
        long getDemoFlag();

        default boolean isDemo() {
            return getDemoFlag() != 0;
        }
    }

    interface ServiceRow extends DemoRow {
        Long getId();

        String getItemName();

        String getDirection();

        Long getAmountCents();

        String getOrderNo();

        Long getFundId();

        Long getEvidenceFileId();

        String getNote();

        LocalDateTime getCreatedAt();

        String getProviderNickname();

        String getPayeeNickname();

        String getConfirmedByNickname();
    }

    interface FundRow extends DemoRow {
        Long getFundId();

        String getOrderNo();

        String getFundType();

        Long getAmountCents();

        String getSettlement();

        String getDueContext();

        String getNote();

        String getPayerNickname();

        String getPayeeNickname();

        LocalDateTime getPayerDeclaredAt();

        LocalDateTime getPayeeConfirmedAt();
    }

    interface OrderRow extends DemoRow {
        String getOrderNo();

        String getOrderType();

        String getStage();

        LocalDateTime getCreatedAt();

        LocalDateTime getCompletedAt();

        String getBuyerNickname();

        String getOwnerNickname();

        Long getTradeAmountCents();

        Long getDepositCents();

        Long getServiceFeeCents();
    }
}
