package com.educycle.ai.controller;

import jakarta.validation.Valid;
import com.educycle.ai.dto.AiTaskDto;
import com.educycle.ai.service.AiTaskService;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/** 后台 AI 任务监控（10 §3）：flowType/status/from/to 可选筛选。 */
@Validated
@RestController
@RequestMapping("/api/v1/admin/ai/tasks")
public class AdminAiTaskController {

    private final AiTaskService aiTaskService;

    public AdminAiTaskController(AiTaskService aiTaskService) {
        this.aiTaskService = aiTaskService;
    }

    @GetMapping
    public PageResponse<AiTaskDto.AdminItem> list(
            @RequestParam(name = "flowType", required = false) String flowType,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(name = "to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @Valid PageQuery query) {
        return aiTaskService.adminList(flowType, status, from, to, query.toPageable());
    }
}
