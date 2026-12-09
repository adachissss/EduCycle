package com.educycle.governance.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.governance.domain.CaseKind;
import com.educycle.governance.domain.CaseRecord;
import com.educycle.governance.domain.CaseStatus;
import com.educycle.governance.domain.ReasonType;
import com.educycle.infrastructure.persistence.CrudMapper;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

@Mapper
public interface CaseRecordRepository extends CrudMapper<CaseRecord> {

    default Page<CaseRecord> reportedBy(long me, Pageable page) {
        return PageableExecutionUtils.getPage(listReportedBy(me, page), page, () -> countReportedBy(me));
    }

    List<CaseRecord> listReportedBy(@Param("me") long me, @Param("page") Pageable page);

    long countReportedBy(@Param("me") long me);

    default Page<CaseRecord> involving(long me, Pageable page) {
        return PageableExecutionUtils.getPage(listInvolving(me, page), page, () -> countInvolving(me));
    }

    List<CaseRecord> listInvolving(@Param("me") long me, @Param("page") Pageable page);

    long countInvolving(@Param("me") long me);

    default Page<CaseRecord> adminPage(CaseKind kind, CaseStatus status, ReasonType reasonType, Pageable page) {
        return PageableExecutionUtils.getPage(listForAdmin(kind, status, reasonType, page), page,
                () -> countForAdmin(kind, status, reasonType));
    }

    List<CaseRecord> listForAdmin(@Param("kind") CaseKind kind, @Param("status") CaseStatus status,
                                   @Param("reasonType") ReasonType reasonType, @Param("page") Pageable page);

    long countForAdmin(@Param("kind") CaseKind kind, @Param("status") CaseStatus status,
                        @Param("reasonType") ReasonType reasonType);

    default long countByOrderIdAndStatusIn(long orderId, List<CaseStatus> statuses) {
        if (statuses.isEmpty()) return 0;
        return selectCount(Wrappers.<CaseRecord>lambdaQuery()
                .eq(CaseRecord::getOrderId, orderId).in(CaseRecord::getStatus, statuses));
    }

    default List<CaseRecord> findByOrderIdAndStatusIn(long orderId, List<CaseStatus> statuses) {
        if (statuses.isEmpty()) return List.of();
        return selectList(Wrappers.<CaseRecord>lambdaQuery()
                .eq(CaseRecord::getOrderId, orderId).in(CaseRecord::getStatus, statuses));
    }
}
