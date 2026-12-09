package com.educycle.governance.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.governance.domain.Appeal;
import com.educycle.governance.domain.AppealStatus;
import com.educycle.infrastructure.persistence.CrudMapper;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

@Mapper
public interface AppealRepository extends CrudMapper<Appeal> {

    default Optional<Appeal> findBySanctionId(long sanctionId) {
        return Optional.ofNullable(selectOne(Wrappers.<Appeal>lambdaQuery().eq(Appeal::getSanctionId, sanctionId)));
    }

    default Page<Appeal> adminPage(AppealStatus status, Pageable page) {
        return PageableExecutionUtils.getPage(listForAdmin(status, page), page,
                () -> countForAdmin(status));
    }

    List<Appeal> listForAdmin(@Param("status") AppealStatus status, @Param("page") Pageable page);

    long countForAdmin(@Param("status") AppealStatus status);
}
