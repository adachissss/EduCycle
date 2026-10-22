package com.educycle.ai.repository;

import com.educycle.ai.domain.AiFlowType;
import com.educycle.ai.domain.AiTask;
import com.educycle.ai.domain.AiTaskStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import org.springframework.transaction.annotation.Transactional;

public interface AiTaskRepository extends JpaRepository<AiTask, Long> {

    /** 当日（按 Asia/Shanghai 日界）该用户该流程已创建任务数（10 §3 限额）。 */
    long countByInitiatorIdAndFlowTypeAndCreatedAtAfter(long initiatorId, AiFlowType flowType, Instant after);

    /** PENDING → PROCESSING 条件更新；0 行 = 已终止/已被启动恢复接管。 */
    @Modifying
    @Transactional
    @Query("update AiTask t set t.status = com.educycle.ai.domain.AiTaskStatus.PROCESSING "
            + "where t.id = :id and t.status = com.educycle.ai.domain.AiTaskStatus.PENDING")
    int markProcessing(@Param("id") long id);

    /** PENDING/PROCESSING → 终态条件更新；0 行 = 已终结，不覆盖。 */
    @Modifying
    @Transactional
    @Query("update AiTask t set t.status = :status, t.output = :output, t.errorMessage = :errorMessage, "
            + "t.durationMs = :durationMs, t.finishedAt = :finishedAt "
            + "where t.id = :id and (t.status = com.educycle.ai.domain.AiTaskStatus.PENDING "
            + "or t.status = com.educycle.ai.domain.AiTaskStatus.PROCESSING)")
    int finish(@Param("id") long id, @Param("status") AiTaskStatus status,
               @Param("output") Map<String, Object> output, @Param("errorMessage") String errorMessage,
               @Param("durationMs") Integer durationMs, @Param("finishedAt") Instant finishedAt);

    /** 应用启动恢复：未完成任务（PENDING/PROCESSING）置 FAILED，允许用户重试（10 §3）。 */
    @Modifying
    @Query("update AiTask t set t.status = com.educycle.ai.domain.AiTaskStatus.FAILED, "
            + "t.errorMessage = :errorMessage, t.finishedAt = :now "
            + "where t.status = com.educycle.ai.domain.AiTaskStatus.PENDING "
            + "or t.status = com.educycle.ai.domain.AiTaskStatus.PROCESSING")
    long markUnfinishedFailed(@Param("errorMessage") String errorMessage, @Param("now") Instant now);

    /** 最新成功交接清单建议（05 模板接口读取，10 §4.5）。 */
    @Query(value = "select * from ai_task where flow_type = 'HANDOVER_CHECKLIST' and ref_type = 'ITEM' "
            + "and ref_id = :itemId and status = 'SUCCEEDED' and input_summary ->> 'handoverKind' = :kind "
            + "order by id desc limit 1", nativeQuery = true)
    Optional<AiTask> findLatestSucceededHandoverChecklist(@Param("itemId") long itemId,
                                                          @Param("kind") String kind);

    String ADMIN_FILTER =
            " where (cast(:flowType as varchar) is null or t.flow_type = :flowType) "
            + "and (cast(:status as varchar) is null or t.status = :status) "
            + "and (cast(:fromTs as timestamptz) is null or t.created_at >= :fromTs) "
            + "and (cast(:toTs as timestamptz) is null or t.created_at < :toTs) ";

    /** 后台监控（10 §3）：按流程/状态/创建时间筛选，倒序。 */
    @Query(value =
            "select t.id as id, t.flow_type as flowType, t.initiator_id as initiatorId, "
            + "t.ref_type as refType, t.ref_id as refId, t.prompt_config_key as promptConfigKey, "
            + "t.model_id as modelId, t.status as status, t.error_message as errorMessage, "
            + "t.duration_ms as durationMs, t.input_summary as inputSummary, t.output as output, "
            + "t.created_at as createdAt, t.finished_at as finishedAt "
            + "from ai_task t " + ADMIN_FILTER + " order by t.id desc",
            countQuery = "select count(*) from ai_task t " + ADMIN_FILTER,
            nativeQuery = true)
    Page<AdminRow> adminPage(@Param("flowType") String flowType, @Param("status") String status,
                             @Param("fromTs") Instant fromTs, @Param("toTs") Instant toTs,
                             Pageable pageable);

    /** 后台列表行（jsonb 以字符串返回，服务层转 Map）。 */
    interface AdminRow {
        Long getId();

        String getFlowType();

        Long getInitiatorId();

        String getRefType();

        Long getRefId();

        String getPromptConfigKey();

        String getModelId();

        String getStatus();

        String getErrorMessage();

        Integer getDurationMs();

        String getInputSummary();

        String getOutput();

        Instant getCreatedAt();

        Instant getFinishedAt();
    }
}
