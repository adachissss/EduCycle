package com.educycle.trade.repository;

import com.educycle.trade.domain.ItemOccupancy;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ItemOccupancyRepository extends JpaRepository<ItemOccupancy, Long> {

    Optional<ItemOccupancy> findByOrderId(long orderId);

    Optional<ItemOccupancy> findByItemId(long itemId);

    List<ItemOccupancy> findByItemIdIn(List<Long> itemIds);

    /** 释放：只删“该商品且属于本订单”的记录（05 §4.1）。 */
    void deleteByItemIdAndOrderId(long itemId, long orderId);

    long countByOrderId(long orderId);
}
