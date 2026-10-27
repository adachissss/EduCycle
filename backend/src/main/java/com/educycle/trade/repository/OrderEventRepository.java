package com.educycle.trade.repository;

import com.educycle.trade.domain.OrderEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface OrderEventRepository extends JpaRepository<OrderEvent, Long> {

    /** 时间线：最近 50 条（05 §4.3）。 */
    @Query("select e from OrderEvent e where e.orderId = :orderId order by e.createdAt desc, e.id desc")
    List<OrderEvent> findLatest(@Param("orderId") long orderId, Pageable pageable);

    long countByOrderIdAndEventType(long orderId, String eventType);

    /** 是否存在更新的卡片类事件（交易卡片判定最新卡；交接/完成等事件不产生卡片）。 */
    boolean existsByOrderIdAndEventTypeInAndIdGreaterThan(Long orderId, Collection<String> eventTypes, Long id);
}
