package com.educycle.trade.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** 交接单接口 DTO（05 §3.5）。checklist: [{label, result: OK|BAD|NA, note?}]。 */
public final class HandoverDto {

    private HandoverDto() {
    }

    public record SubmitRequest(
            String kind,
            List<Map<String, Object>> checklist,
            String flaws,
            List<String> accessories,
            List<Long> fileIds,
            String note,
            String itemState,
            /** 线下款项处理声明：{offlineSettled, depositRefundCents?, depositDeductionCents?, deductionReason?}。 */
            Map<String, Object> settlementSummary) {
    }

    public record TemplateResponse(
            List<String> baseChecklist,
            List<String> defects,
            List<String> accessories,
            List<String> aiExtraItems,
            List<String> shootHints) {
    }

    public record ListItem(
            String id,
            String kind,
            Integer revision,
            String status,
            String submittedBy,
            String itemState,
            Map<String, Object> settlementSummary,
            List<String> confirmedBy,
            Instant createdAt) {
    }

    public record DetailItem(
            String id,
            String orderId,
            String kind,
            Integer revision,
            String status,
            String submittedBy,
            List<Map<String, Object>> checklist,
            String flaws,
            List<String> accessories,
            String note,
            String itemState,
            Map<String, Object> settlementSummary,
            List<String> confirmedBy,
            List<String> photoFileIds,
            List<String> videoFileIds,
            Instant createdAt) {
    }
}
