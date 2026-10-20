package com.educycle.trade.repository;

import com.educycle.trade.domain.ChangeStatus;
import com.educycle.trade.domain.ChangeType;
import com.educycle.trade.domain.OrderChange;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface OrderChangeRepository extends JpaRepository<OrderChange, Long> {

    Optional<OrderChange> findFirstByOrderIdAndChangeTypeAndStatus(long orderId, ChangeType type, ChangeStatus status);

    @Query("select c from OrderChange c where c.orderId = :orderId order by c.createdAt desc, c.id desc")
    List<OrderChange> findByOrderIdDesc(@Param("orderId") long orderId, Pageable pageable);
}
