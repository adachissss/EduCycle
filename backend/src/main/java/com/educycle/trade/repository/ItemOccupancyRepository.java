package com.educycle.trade.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.infrastructure.persistence.CrudMapper;
import com.educycle.trade.domain.ItemOccupancy;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;
import java.util.Optional;

@Mapper
public interface ItemOccupancyRepository extends CrudMapper<ItemOccupancy> {

    default Optional<ItemOccupancy> findByOrderId(long orderId) {
        return Optional.ofNullable(selectOne(Wrappers.lambdaQuery(ItemOccupancy.class)
                .eq(ItemOccupancy::getOrderId, orderId)));
    }

    default Optional<ItemOccupancy> findByItemId(long itemId) {
        return Optional.ofNullable(selectById(itemId));
    }

    default List<ItemOccupancy> findByItemIdIn(List<Long> itemIds) {
        return itemIds.isEmpty() ? List.of() : selectList(Wrappers.lambdaQuery(ItemOccupancy.class)
                .in(ItemOccupancy::getItemId, itemIds));
    }

    /** 只删除本订单的占用，不能释放其他订单的商品。 */
    default int deleteByItemIdAndOrderId(long itemId, long orderId) {
        return delete(Wrappers.lambdaQuery(ItemOccupancy.class)
                .eq(ItemOccupancy::getItemId, itemId).eq(ItemOccupancy::getOrderId, orderId));
    }

    default long countByOrderId(long orderId) {
        return selectCount(Wrappers.lambdaQuery(ItemOccupancy.class).eq(ItemOccupancy::getOrderId, orderId));
    }
}
