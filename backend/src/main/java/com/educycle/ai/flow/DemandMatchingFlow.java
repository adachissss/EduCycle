package com.educycle.ai.flow;

import com.educycle.ai.domain.AiFlowType;
import com.educycle.ai.domain.AiRefType;
import com.educycle.ai.dto.AiFlowOutput;
import com.educycle.catalog.domain.Category;
import com.educycle.catalog.repository.CategoryRepository;
import com.educycle.demand.domain.DemandStatus;
import com.educycle.demand.domain.RentalDemand;
import com.educycle.demand.dto.DemandDto;
import com.educycle.demand.repository.RentalDemandRepository;
import com.educycle.demand.service.DemandService;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.web.CurrentUser;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 4.3 求租撮合：候选来自 08 规则匹配结果集（≤50 条），AI 仅在候选集内重排并给理由；
 * 输出 itemId 不在候选集或重复 → 整体 AI_INVALID_OUTPUT，前端回退规则排序。
 */
@Component
public class DemandMatchingFlow implements AiFlow {

    private final RentalDemandRepository demandRepository;
    private final CategoryRepository categoryRepository;
    private final DemandService demandService;

    public DemandMatchingFlow(RentalDemandRepository demandRepository,
                              CategoryRepository categoryRepository, DemandService demandService) {
        this.demandRepository = demandRepository;
        this.categoryRepository = categoryRepository;
        this.demandService = demandService;
    }

    @Override
    public AiFlowType type() {
        return AiFlowType.DEMAND_MATCHING;
    }

    @Override
    public AiFlowContext prepare(CurrentUser user, JsonNode input) {
        long demandId = AiInput.id(input, "demandId", true);
        RentalDemand demand = demandRepository.findById(demandId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "求租需求不存在"));
        if (!demand.getPublisherId().equals(user.id()) && !user.isBackend()) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅求租发布者可使用 AI 撮合");
        }
        if (demand.getStatus() != DemandStatus.ACTIVE || !demand.getExpiresAt().isAfter(Instant.now())) {
            throw new BizException(ErrorCode.DEMAND_NOT_ACTIVE, "需求不处于有效状态");
        }
        Category category = categoryRepository.findById(demand.getCategoryId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "品类不存在"));
        List<DemandDto.MatchCandidate> candidates = demandService.ruleMatchCandidates(demandId);

        Map<String, Object> demandInfo = new LinkedHashMap<>();
        demandInfo.put("title", demand.getTitle());
        demandInfo.put("category", category.getName());
        demandInfo.put("startDate", demand.getStartDate().toString());
        demandInfo.put("returnDate", demand.getReturnDate().toString());
        demandInfo.put("maxDailyRentCents", demand.getMaxDailyRentCents());
        if (demand.getDepositBudgetCents() != null) {
            demandInfo.put("depositBudgetCents", demand.getDepositBudgetCents());
        }
        if (!demand.getRequiredAttrs().isEmpty()) {
            demandInfo.put("requiredAttrs", demand.getRequiredAttrs());
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        for (DemandDto.MatchCandidate c : candidates) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", c.itemId());
            row.put("title", c.title());
            row.put("dailyRentCents", c.dailyRentCents());
            row.put("depositCents", c.depositCents());
            row.put("reasons", c.matchReasons());
            row.put("unmet", c.unmet());
            rows.add(row);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("demand", demandInfo);
        payload.put("candidates", rows);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("demandId", demandId);
        summary.put("candidateCount", candidates.size());

        return new AiFlowContext(type().promptKey(), Json.stringify(payload), List.of(),
                type().maxTokens(), AiRefType.DEMAND, demandId, summary);
    }

    @Override
    public Map<String, Object> validateOutput(ObjectNode root, AiFlowContext ctx) {
        AiFlowOutput.DemandMatching out = AiOutput.toValue(root, AiFlowOutput.DemandMatching.class);
        if (out.candidates() == null) {
            throw AiOutput.invalid();
        }
        long demandId = ((Number) ctx.inputSummary().get("demandId")).longValue();
        Set<String> candidateIds = demandService.ruleMatchCandidates(demandId).stream()
                .map(DemandDto.MatchCandidate::itemId)
                .collect(java.util.stream.Collectors.toSet());

        Set<String> seen = new LinkedHashSet<>();
        List<Map<String, Object>> result = new ArrayList<>();
        for (AiFlowOutput.MatchCandidate c : out.candidates()) {
            if (c.itemId() == null || !candidateIds.contains(c.itemId()) || !seen.add(c.itemId())) {
                throw AiOutput.invalid();
            }
            int score = AiOutput.intValue(c.score());
            if (score < 0 || score > 100) {
                throw AiOutput.invalid();
            }
            String reason = AiOutput.trimmed(c.reason(), 200, true);
            List<String> unmet = AiOutput.stringsOrEmpty(c.unmet(), 5, 100);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("itemId", c.itemId());
            row.put("score", score);
            row.put("reason", reason);
            row.put("unmet", unmet);
            result.add(row);
        }
        return Map.of("candidates", result);
    }
}
