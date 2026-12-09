package com.educycle.ai.service;

import com.educycle.ai.dto.AiTaskDto;
import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageResponse;
import org.springframework.data.domain.Pageable;

import java.time.Instant;

/** AI 任务的提交、查询与后台监控。 */
public interface AiTaskService {

    /** POST /ai/tasks：校验入参与对象归属 → 写 PENDING → 提交有界执行器。 */
    AiTaskDto.Created create(CurrentUser user, AiTaskDto.Request req);

    /** GET /ai/tasks/{id}：仅发起人可见（404 不暴露存在性）。 */
    AiTaskDto.Detail get(long me, long taskId);

    /** GET /admin/ai/tasks：后台监控（10 §3）。 */
    PageResponse<AiTaskDto.AdminItem> adminList(String flowType, String status, Instant from, Instant to,
                                                Pageable pageable);
}
