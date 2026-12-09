package com.educycle.ai.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.ai.domain.AiFlowType;
import com.educycle.ai.domain.AiTask;
import com.educycle.ai.domain.AiTaskStatus;
import com.educycle.infrastructure.persistence.CrudMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Mapper
public interface AiTaskRepository extends CrudMapper<AiTask> {
    default long countByInitiatorIdAndFlowTypeAndCreatedAtAfter(long initiatorId, AiFlowType flowType, Instant after) {
        return selectCount(Wrappers.<AiTask>lambdaQuery()
                .eq(AiTask::getInitiatorId, initiatorId).eq(AiTask::getFlowType, flowType)
                .gt(AiTask::getCreatedAt, after));
    }

    @Transactional
    int markProcessing(@Param("id") long id);

    @Transactional
    int finish(@Param("id") long id, @Param("status") AiTaskStatus status,
               @Param("output") Map<String, Object> output, @Param("errorMessage") String errorMessage,
               @Param("durationMs") Integer durationMs, @Param("finishedAt") Instant finishedAt);

    long markUnfinishedFailed(@Param("errorMessage") String errorMessage, @Param("now") Instant now);

    Optional<AiTask> findLatestSucceededHandoverChecklist(@Param("itemId") long itemId, @Param("kind") String kind);

    record Filter(AiFlowType flowType, AiTaskStatus status, Instant from, Instant to) {}

    default Page<AiTask> adminPage(AiFlowType flowType, AiTaskStatus status, Instant from, Instant to, Pageable page) {
        Filter filter = new Filter(flowType, status, from, to);
        return PageableExecutionUtils.getPage(adminRows(filter, page), page, () -> adminCount(filter));
    }

    List<AiTask> adminRows(@Param("f") Filter filter, @Param("page") Pageable page);
    long adminCount(@Param("f") Filter filter);
}
