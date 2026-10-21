package com.educycle.ai.controller;

import com.educycle.ai.dto.AiTaskDto;
import com.educycle.ai.service.AiTaskService;
import com.educycle.infrastructure.web.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 学生端 AI 任务（10 §4 统一接口）：POST 创建（202 + 任务 ID），GET 轮询。
 * 所有 AI 请求由后端发起，前端不接触模型密钥。
 */
@Validated
@RestController
@RequestMapping("/api/v1/ai/tasks")
public class AiTaskController {

    private final AiTaskService aiTaskService;

    public AiTaskController(AiTaskService aiTaskService) {
        this.aiTaskService = aiTaskService;
    }

    @PostMapping
    public ResponseEntity<AiTaskDto.Created> create(@Valid @RequestBody AiTaskDto.Request req) {
        return ResponseEntity.status(202)
                .body(aiTaskService.create(CurrentUser.require(), req));
    }

    @GetMapping("/{id}")
    public AiTaskDto.Detail get(@PathVariable("id") long id) {
        return aiTaskService.get(CurrentUser.require().id(), id);
    }
}
