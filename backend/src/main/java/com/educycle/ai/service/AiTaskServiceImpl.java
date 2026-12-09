package com.educycle.ai.service;

import com.educycle.ai.domain.AiFlowType;
import com.educycle.ai.domain.AiTask;
import com.educycle.ai.domain.AiTaskStatus;
import com.educycle.ai.dto.AiTaskDto;
import com.educycle.ai.flow.AiFlow;
import com.educycle.ai.flow.AiFlowContext;
import com.educycle.ai.model.ModelClient;
import com.educycle.ai.model.ModelRequest;
import com.educycle.ai.model.ModelResult;
import com.educycle.ai.repository.AiTaskRepository;
import com.educycle.infrastructure.config.EduCycleProperties;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.educycle.infrastructure.persistence.DatabaseTime.fromUtc;

/**
 * AI 任务服务（10 §3/§4）：创建（流程白名单、对象归属、每日限额）→ 有界执行 →
 * 轮询与后台监控。任务错误只暴露稳定业务错误码；AI 建议与业务处置分开保存。
 */
@Service("aiTaskService")
public class AiTaskServiceImpl implements AiTaskService {

    private static final Logger log = LoggerFactory.getLogger(AiTaskService.class);
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final AiTaskRepository taskRepository;
    private final AiTaskExecutor executor;
    private final ModelClient modelClient;
    private final EduCycleProperties props;
    private final ObjectMapper mapper;
    private final Map<AiFlowType, AiFlow> flows;

    public AiTaskServiceImpl(AiTaskRepository taskRepository, AiTaskExecutor executor, ModelClient modelClient,
                         EduCycleProperties props, ObjectMapper mapper, List<AiFlow> flowList) {
        this.taskRepository = taskRepository;
        this.executor = executor;
        this.modelClient = modelClient;
        this.props = props;
        this.mapper = mapper;
        this.flows = flowList.stream().collect(Collectors.toMap(AiFlow::type, Function.identity()));
    }

    /** POST /ai/tasks：校验入参与对象归属 → 写 PENDING → 提交有界执行器。 */
    @Override
    @Transactional
    public AiTaskDto.Created create(CurrentUser user, AiTaskDto.Request req) {
        AiFlowType flowType = AiFlowType.from(req.flowType())
                .orElseThrow(() -> new BizException(ErrorCode.VALIDATION_ERROR, "未知的流程类型"));
        AiFlow flow = flows.get(flowType);
        if (req.input() == null || !req.input().isObject()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "input 必须是 JSON 对象");
        }
        AiFlowContext ctx = flow.prepare(user, req.input());
        checkDailyLimit(user.id(), flowType);

        AiTask task = new AiTask();
        task.setFlowType(flowType);
        task.setInitiatorId(user.id());
        task.setRefType(ctx.refType());
        task.setRefId(ctx.refId());
        task.setInputSummary(ctx.inputSummary());
        task.setPromptConfigKey(ctx.promptKey());
        task.setModelId(modelId());
        task.setStatus(AiTaskStatus.PENDING);
        AiTask saved = taskRepository.saveAndFlush(task);

        // 提交后再入队：worker 读不到未提交行会卡死在 PENDING
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    executor.execute(() -> run(saved.getId(), flowType, flow, ctx));
                } catch (RejectedExecutionException e) {
                    finish(saved.getId(), AiTaskStatus.FAILED, null, ErrorCode.AI_BUSY.name(), 0);
                }
            }
        });
        return new AiTaskDto.Created(String.valueOf(saved.getId()), AiTaskStatus.PENDING.name());
    }

    /** GET /ai/tasks/{id}：仅发起人可见（404 不暴露存在性）。 */
    @Override
    @Transactional(readOnly = true)
    public AiTaskDto.Detail get(long me, long taskId) {
        AiTask task = requireOwned(me, taskId);
        return new AiTaskDto.Detail(
                String.valueOf(task.getId()), task.getFlowType().name(), task.getStatus().name(),
                task.getOutput(), task.getErrorMessage(), task.getDurationMs(),
                task.getCreatedAt(), task.getFinishedAt());
    }

    /** GET /admin/ai/tasks：后台监控（10 §3）。 */
    @Override
    @Transactional(readOnly = true)
    public PageResponse<AiTaskDto.AdminItem> adminList(String flowType, String status,
                                                       Instant from, Instant to, Pageable pageable) {
        AiFlowType flow = flowType == null || flowType.isBlank() ? null
                : AiFlowType.from(flowType).orElseThrow(() ->
                new BizException(ErrorCode.VALIDATION_ERROR, "flowType 取值非法"));
        AiTaskStatus st = status == null || status.isBlank() ? null
                : AiTaskStatus.from(status).orElseThrow(() ->
                new BizException(ErrorCode.VALIDATION_ERROR, "status 取值非法"));
        Page<AiTaskRepository.AdminRow> page = taskRepository.adminPage(
                flow == null ? null : flow.name(), st == null ? null : st.name(), from, to, pageable);
        List<AiTaskDto.AdminItem> items = page.getContent().stream().map(this::toAdminItem).toList();
        return PageResponse.of(items, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    // ---------- 执行 ----------

    private void run(long taskId, AiFlowType flowType, AiFlow flow, AiFlowContext ctx) {
        long startNanos = System.nanoTime();
        markProcessing(taskId);
        try {
            ModelResult result = modelClient.chat(new ModelRequest(
                    ctx.promptKey(), ctx.userText(), ctx.imageDataUrls(), ctx.maxTokens()));
            Map<String, Object> output = flow.validateOutput(parseOutput(result.content()), ctx);
            int durationMs = durationMillis(startNanos);
            finish(taskId, AiTaskStatus.SUCCEEDED, output, null, durationMs);
            log.info("AI 任务成功 taskId={} flow={} providerRequestId={} durationMs={}",
                    taskId, flowType, result.providerRequestId(), durationMs);
        } catch (BizException e) {
            finish(taskId, AiTaskStatus.FAILED, null, e.errorCode().name(), durationMillis(startNanos));
            log.warn("AI 任务失败 taskId={} flow={} code={} durationMs={}",
                    taskId, flowType, e.errorCode(), durationMillis(startNanos));
        } catch (Exception e) {
            log.error("AI 任务执行异常 taskId={} flow={}", taskId, flowType, e);
            finish(taskId, AiTaskStatus.FAILED, null, ErrorCode.AI_PROVIDER_UNAVAILABLE.name(),
                    durationMillis(startNanos));
        }
    }

    /** 模型输出 JSON 解析（10 §2.4）：必须是一个 JSON 对象。 */
    private ObjectNode parseOutput(String content) {
        try {
            JsonNode node = mapper.readTree(content);
            if (!node.isObject()) {
                throw new BizException(ErrorCode.AI_INVALID_OUTPUT, "AI 输出不是 JSON 对象");
            }
            return (ObjectNode) node;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(ErrorCode.AI_INVALID_OUTPUT, "AI 输出不是合法 JSON");
        }
    }

    private void markProcessing(long taskId) {
        taskRepository.markProcessing(taskId);
    }

    private void finish(long taskId, AiTaskStatus status, Map<String, Object> output,
                        String errorCode, int durationMs) {
        taskRepository.finish(taskId, status, output, errorCode, durationMs, Instant.now());
    }

    private AiTask requireOwned(long me, long taskId) {
        AiTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "AI 任务不存在"));
        if (!task.getInitiatorId().equals(me)) {
            throw new BizException(ErrorCode.NOT_FOUND, "AI 任务不存在");
        }
        return task;
    }

    /** 限额：ai-per-day 次/天/用户/流程（0 = 不限；总开关关闭时跳过），按 Asia/Shanghai 日界统计。 */
    private void checkDailyLimit(long userId, AiFlowType flowType) {
        int limit = props.getRateLimit().getAiPerDay();
        if (!props.getRateLimit().isEnabled() || limit <= 0) {
            return;
        }
        Instant dayStart = Instant.from(LocalDate.now(ZONE).atStartOfDay(ZONE));
        long used = taskRepository.countByInitiatorIdAndFlowTypeAndCreatedAtAfter(userId, flowType, dayStart);
        if (used >= limit) {
            throw new BizException(ErrorCode.AI_TASK_LIMIT, "今日 AI 次数已用完，请明天再试");
        }
    }

    private String modelId() {
        String model = props.getAi().getModel();
        return model == null || model.isBlank() ? "deepseek-flash" : model;
    }

    private static int durationMillis(long startNanos) {
        return (int) ((System.nanoTime() - startNanos) / 1_000_000L);
    }

    private AiTaskDto.AdminItem toAdminItem(AiTaskRepository.AdminRow row) {
        return new AiTaskDto.AdminItem(
                String.valueOf(row.getId()), row.getFlowType(),
                row.getInitiatorId() == null ? null : String.valueOf(row.getInitiatorId()),
                row.getRefType(), row.getRefId() == null ? null : String.valueOf(row.getRefId()),
                row.getPromptConfigKey(), row.getModelId(), row.getStatus(), row.getErrorMessage(),
                row.getDurationMs(), jsonMap(row.getInputSummary()), jsonMap(row.getOutput()),
                fromUtc(row.getCreatedAt()), fromUtc(row.getFinishedAt()));
    }

    private Map<String, Object> jsonMap(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonNode node = mapper.readTree(json);
            return node.isObject() ? mapper.convertValue(node, Map.class) : Map.of("value", node);
        } catch (Exception e) {
            return null;
        }
    }
}
