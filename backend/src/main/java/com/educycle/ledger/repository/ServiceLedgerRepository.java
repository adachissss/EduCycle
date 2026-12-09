package com.educycle.ledger.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.infrastructure.persistence.CrudMapper;
import com.educycle.ledger.domain.ServiceLedger;
import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface ServiceLedgerRepository extends CrudMapper<ServiceLedger> {
    default boolean existsByFundId(Long id) {
        return exists(Wrappers.<ServiceLedger>lambdaQuery().eq(ServiceLedger::getFundId, id));
    }

    default List<ServiceLedger> findByOrderId(long id) {
        return selectList(Wrappers.<ServiceLedger>lambdaQuery().eq(ServiceLedger::getOrderId, id));
    }

    record ServiceFilter(Instant from, Instant to, String direction) {}
    record FundFilter(Instant from, Instant to, String fundType, String orderNo, String settlement, boolean confirmed) {}
    record OrderFilter(Instant from, Instant to, String orderType, String stage) {}

    default Page<ServiceRow> servicePage(Instant from, Instant to, String direction, Pageable page) {
        var f = new ServiceFilter(from, to, direction);
        return PageableExecutionUtils.getPage(serviceRows(f, page), page, () -> countServiceRows(f));
    }

    default Page<FundRow> fundsPage(Instant from, Instant to, String fundType, String orderNo,
                                    String settlement, boolean confirmed, Pageable page) {
        var f = new FundFilter(from, to, fundType, orderNo, settlement, confirmed);
        return PageableExecutionUtils.getPage(fundRows(f, page), page, () -> countFundRows(f));
    }

    default Page<OrderRow> ordersPage(Instant from, Instant to, String orderType, String stage, Pageable page) {
        var f = new OrderFilter(from, to, orderType, stage);
        return PageableExecutionUtils.getPage(orderRows(f, page), page, () -> countOrderRows(f));
    }

    List<ServiceRow> serviceRows(@Param("f") ServiceFilter f, @Param("page") Pageable page);
    long countServiceRows(@Param("f") ServiceFilter f);
    List<FundRow> fundRows(@Param("f") FundFilter f, @Param("page") Pageable page);
    long countFundRows(@Param("f") FundFilter f);
    List<OrderRow> orderRows(@Param("f") OrderFilter f, @Param("page") Pageable page);
    long countOrderRows(@Param("f") OrderFilter f);

    @Getter @Setter
    class DemoRow {
        private boolean demo;
    }

    @Getter @Setter
    class ServiceRow extends DemoRow {
        private Long id;
        private String itemName;
        private String direction;
        private Long amountCents;
        private String orderNo;
        private Long fundId;
        private Long evidenceFileId;
        private String note;
        private LocalDateTime createdAt;
        private String providerNickname;
        private String payeeNickname;
        private String confirmedByNickname;
    }

    @Getter @Setter
    class FundRow extends DemoRow {
        private Long fundId;
        private String orderNo;
        private String fundType;
        private Long amountCents;
        private String settlement;
        private String dueContext;
        private String note;
        private String payerNickname;
        private String payeeNickname;
        private LocalDateTime payerDeclaredAt;
        private LocalDateTime payeeConfirmedAt;
    }

    @Getter @Setter
    class OrderRow extends DemoRow {
        private String orderNo;
        private String orderType;
        private String stage;
        private LocalDateTime createdAt;
        private LocalDateTime completedAt;
        private String buyerNickname;
        private String ownerNickname;
        private Long tradeAmountCents;
        private Long depositCents;
        private Long serviceFeeCents;
    }
}
