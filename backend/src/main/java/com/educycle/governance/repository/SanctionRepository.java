package com.educycle.governance.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.governance.domain.Sanction;
import com.educycle.governance.domain.SanctionStatus;
import com.educycle.infrastructure.persistence.CrudMapper;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

@Mapper
public interface SanctionRepository extends CrudMapper<Sanction> {

    default List<Sanction> findByUserIdOrderByEffectiveAtDescIdDesc(long userId) {
        return selectList(Wrappers.<Sanction>lambdaQuery().eq(Sanction::getUserId, userId)
                .orderByDesc(Sanction::getEffectiveAt, Sanction::getId));
    }

    default List<Sanction> findByStatus(SanctionStatus status) {
        return selectList(Wrappers.<Sanction>lambdaQuery().eq(Sanction::getStatus, status));
    }

    /** sanction-expire：NULL 和未过期记录均不进入清理批次。 */
    default List<Sanction> findByStatusAndExpiresAtIsNotNullAndExpiresAtLessThanEqual(SanctionStatus status, Instant now) {
        return selectList(Wrappers.<Sanction>lambdaQuery().eq(Sanction::getStatus, status)
                .le(Sanction::getExpiresAt, now));
    }

    default List<Sanction> findByCaseIdOrderByCreatedAtAscIdAsc(long caseId) {
        return selectList(Wrappers.<Sanction>lambdaQuery().eq(Sanction::getCaseId, caseId)
                .orderByAsc(Sanction::getCreatedAt, Sanction::getId));
    }

    default Page<Sanction> adminPage(SanctionStatus status, Long userId, Pageable page) {
        return PageableExecutionUtils.getPage(listForAdmin(status, userId, page), page,
                () -> countForAdmin(status, userId));
    }

    List<Sanction> listForAdmin(@Param("status") SanctionStatus status, @Param("userId") Long userId,
                                 @Param("page") Pageable page);

    long countForAdmin(@Param("status") SanctionStatus status, @Param("userId") Long userId);
}
