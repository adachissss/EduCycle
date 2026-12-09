package com.educycle.trade.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.infrastructure.persistence.CrudMapper;
import com.educycle.trade.domain.ChangeStatus;
import com.educycle.trade.domain.ChangeType;
import com.educycle.trade.domain.OrderChange;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;

@Mapper
public interface OrderChangeRepository extends CrudMapper<OrderChange> {

    default Optional<OrderChange> findFirstByOrderIdAndChangeTypeAndStatus(long orderId, ChangeType type,
                                                                           ChangeStatus status) {
        return Optional.ofNullable(selectOne(Wrappers.lambdaQuery(OrderChange.class)
                .eq(OrderChange::getOrderId, orderId).eq(OrderChange::getChangeType, type)
                .eq(OrderChange::getStatus, status).last("LIMIT 1")));
    }

    default Optional<OrderChange> findFirstByOrderIdAndStatus(long orderId, ChangeStatus status) {
        return Optional.ofNullable(selectOne(Wrappers.lambdaQuery(OrderChange.class)
                .eq(OrderChange::getOrderId, orderId).eq(OrderChange::getStatus, status).last("LIMIT 1")));
    }

    /** 行锁在调用方的写事务中持有到提交。 */
    Optional<OrderChange> lockById(@Param("id") long id);

    List<OrderChange> findByOrderIdDesc(@Param("orderId") long orderId, @Param("page") Pageable pageable);
}
