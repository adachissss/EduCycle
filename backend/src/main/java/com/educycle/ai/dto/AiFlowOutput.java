package com.educycle.ai.dto;

import java.util.List;

/**
 * 五类流程的结构化输出 DTO（10 §4）。
 * 模型返回 JSON 解析为对应记录后，由流程做流程级校验并规范化。
 */
public final class AiFlowOutput {

    private AiFlowOutput() {
    }

    /** 4.1 发布助手：草稿，用户核实后自行发布。 */
    public record PublishAssist(String title, String description, String categoryCode, String conditionGrade,
                                List<String> conditionClues, List<String> unknownFields, List<String> questions) {
    }

    /** 4.2 双轨定价：金额单位分；不出售/不出租的区间为 [0,0]。 */
    public record DualPricing(List<Long> saleRange, List<Long> dailyRentRange, String basis,
                              Integer sampleCount, List<String> caveats) {
    }

    /** 4.3 求租撮合：仅在规则候选集内重排。 */
    public record DemandMatching(List<MatchCandidate> candidates) {
    }

    public record MatchCandidate(String itemId, Integer score, String reason, List<String> unmet) {
    }

    /** 4.4 内容审核：AI 建议，最终处置由人工决定。 */
    public record ContentReview(List<String> riskTypes, List<Hit> hits, String suggestedAction, Double confidence) {
    }

    public record Hit(String content, String type) {
    }

    /** 4.5 交接清单：仅追加建议项与拍摄建议，不删品类基础项。 */
    public record HandoverChecklist(List<String> extraItems, List<String> shootHints) {
    }
}
