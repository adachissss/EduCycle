package com.educycle.governance.repository;

import com.educycle.governance.domain.CaseKind;
import com.educycle.governance.domain.CaseRecord;
import com.educycle.governance.domain.CaseStatus;
import com.educycle.governance.domain.ReasonType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface CaseRecordRepository extends JpaRepository<CaseRecord, Long> {

    /** 我发起的案件。 */
    @Query("select c from CaseRecord c where c.reporterId = :me order by c.createdAt desc, c.id desc")
    Page<CaseRecord> reportedBy(@Param("me") long me, Pageable pageable);

    /** 涉及我的案件：被举报人，或订单参与方。 */
    @Query("select c from CaseRecord c where (c.targetUserId = :me or (c.orderId is not null "
            + "and exists (select o from com.educycle.trade.domain.TradeOrder o where o.id = c.orderId "
            + "and (o.buyerId = :me or o.ownerId = :me)))) "
            + "order by c.createdAt desc, c.id desc")
    Page<CaseRecord> involving(@Param("me") long me, Pageable pageable);

    /** 后台案件查询（kind/status/reasonType 可选过滤）。 */
    @Query("select c from CaseRecord c where "
            + "(:kind is null or c.kind = :kind) "
            + "and (:status is null or c.status = :status) "
            + "and (:reasonType is null or c.reasonType = :reasonType) "
            + "order by c.createdAt desc, c.id desc")
    Page<CaseRecord> adminPage(@Param("kind") CaseKind kind, @Param("status") CaseStatus status,
                               @Param("reasonType") ReasonType reasonType, Pageable pageable);

    /** 订单未决案件（OPEN/PROCESSING），用于 dispute_flag 重算。 */
    long countByOrderIdAndStatusIn(long orderId, List<CaseStatus> statuses);

    List<CaseRecord> findByOrderIdAndStatusIn(long orderId, List<CaseStatus> statuses);
}
