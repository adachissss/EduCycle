package com.educycle.trade.repository;

import com.educycle.trade.domain.HandoverKind;
import com.educycle.trade.domain.HandoverRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface HandoverRecordRepository extends JpaRepository<HandoverRecord, Long> {

    /** 该 kind 最新修订。 */
    @Query("select h from HandoverRecord h where h.orderId = :orderId and h.kind = :kind "
            + "order by h.revision desc, h.id desc fetch first 1 rows only")
    Optional<HandoverRecord> findLatestByOrderAndKind(@Param("orderId") long orderId,
                                                      @Param("kind") HandoverKind kind);

    @Query("select h from HandoverRecord h where h.orderId = :orderId "
            + "and h.kind = :kind and h.revision = :revision")
    Optional<HandoverRecord> findByOrderKindRevision(@Param("orderId") long orderId,
                                                     @Param("kind") HandoverKind kind,
                                                     @Param("revision") int revision);

    /** 订单各交接类型的最新修订。 */
    @Query("select h from HandoverRecord h where h.orderId = :orderId "
            + "and h.revision = (select max(r.revision) from HandoverRecord r "
            + "where r.orderId = h.orderId and r.kind = h.kind) order by h.kind")
    List<HandoverRecord> findLatestPerKind(@Param("orderId") long orderId);

    @Query(value = "select * from handover_record where order_id = :orderId "
            + "order by created_at asc, id asc", nativeQuery = true)
    List<HandoverRecord> findByOrderIdAsc(@Param("orderId") long orderId);

    long countByOrderId(long orderId);

    /** 文件读权限规则：由交接单 id 反查所属订单 id。 */
    @Query("select distinct h.orderId from HandoverRecord h where h.id in :ids")
    List<Long> findOrderIdsByIds(@Param("ids") List<Long> ids);
}
