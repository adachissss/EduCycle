package com.educycle.demand.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.demand.domain.DemandStatus;
import com.educycle.demand.domain.RentalDemand;
import com.educycle.infrastructure.persistence.CrudMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Mapper
public interface RentalDemandRepository extends CrudMapper<RentalDemand> {

    default Page<Long> listPage(Long categoryId, String keyword, Pageable page) {
        return PageableExecutionUtils.getPage(listIds(categoryId, keyword, page),
                page, () -> countListed(categoryId, keyword));
    }

    List<Long> listIds(@Param("categoryId") Long categoryId, @Param("keyword") String keyword,
                       @Param("page") Pageable page);

    long countListed(@Param("categoryId") Long categoryId, @Param("keyword") String keyword);

    record DemandFilter(Long publisherId, DemandStatus status, Instant expiresAfter) {}

    default Page<RentalDemand> publicByPublisher(long publisherId, Instant now, Pageable page) {
        return demandPage(new DemandFilter(publisherId, DemandStatus.ACTIVE, now), true, page);
    }

    default Page<RentalDemand> publisherPage(long me, DemandStatus status, Pageable page) {
        return demandPage(new DemandFilter(me, status, null), false, page);
    }

    default Page<RentalDemand> adminPage(DemandStatus status, Pageable page) {
        return demandPage(new DemandFilter(null, status, null), false, page);
    }

    private Page<RentalDemand> demandPage(DemandFilter filter, boolean byCreation, Pageable page) {
        return PageableExecutionUtils.getPage(demandRows(filter, byCreation, page),
                page, () -> countDemandRows(filter));
    }

    List<RentalDemand> demandRows(@Param("f") DemandFilter filter, @Param("byCreation") boolean byCreation,
                                  @Param("page") Pageable page);

    long countDemandRows(@Param("f") DemandFilter filter);

    default List<RentalDemand> findByStatusAndExpiresAtBefore(DemandStatus status, Instant now) {
        return selectList(Wrappers.<RentalDemand>lambdaQuery().eq(RentalDemand::getStatus, status)
                .lt(RentalDemand::getExpiresAt, now));
    }

    default long countByStatus(DemandStatus status) {
        return selectCount(Wrappers.<RentalDemand>lambdaQuery().eq(RentalDemand::getStatus, status));
    }

    List<Long> matchCandidateIds(@Param("demandId") long demandId, @Param("rentDays") long rentDays,
                                 @Param("required") Map<String, String> required, @Param("limit") int limit);
}
