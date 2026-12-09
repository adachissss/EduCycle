package com.educycle.ai.service;

import com.educycle.ai.dto.AiFlowOutput;
import com.educycle.ai.repository.AiTaskRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * AI 建议读取（10 §4.5）：05 交接模板接口取最新成功的交接清单建议；
 * 无成功任务返回 null，模板接口只返回固定模板。
 */
@Service("aiSuggestionService")
public class AiSuggestionServiceImpl implements AiSuggestionService {

    private final AiTaskRepository taskRepository;
    private final ObjectMapper mapper;

    public AiSuggestionServiceImpl(AiTaskRepository taskRepository, ObjectMapper mapper) {
        this.taskRepository = taskRepository;
        this.mapper = mapper;
    }

    @Override
    @Transactional(readOnly = true)
    public AiFlowOutput.HandoverChecklist latestHandoverChecklist(long itemId, String handoverKind) {
        return taskRepository.findLatestSucceededHandoverChecklist(itemId, handoverKind)
                .map(task -> {
                    try {
                        return mapper.convertValue(task.getOutput(), AiFlowOutput.HandoverChecklist.class);
                    } catch (RuntimeException e) {
                        return null;
                    }
                })
                .orElse(null);
    }
}
