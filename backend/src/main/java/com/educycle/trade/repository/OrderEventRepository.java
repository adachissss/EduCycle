package com.educycle.trade.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.infrastructure.persistence.CrudMapper;
import com.educycle.trade.domain.OrderEvent;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.data.domain.Pageable;

import java.util.Collection;
import java.util.List;

@Mapper
public interface OrderEventRepository extends CrudMapper<OrderEvent> {

    List<OrderEvent> findLatest(@Param("orderId") long orderId, @Param("page") Pageable pageable);

    default long countByOrderIdAndEventType(long orderId, String eventType) {
        return selectCount(Wrappers.lambdaQuery(OrderEvent.class).eq(OrderEvent::getOrderId, orderId)
                .eq(OrderEvent::getEventType, eventType));
    }

    default boolean existsByOrderIdAndEventTypeInAndIdGreaterThan(Long orderId, Collection<String> eventTypes, Long id) {
        return !eventTypes.isEmpty() && exists(Wrappers.lambdaQuery(OrderEvent.class).eq(OrderEvent::getOrderId, orderId)
                .in(OrderEvent::getEventType, eventTypes).gt(OrderEvent::getId, id));
    }
}
