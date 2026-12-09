package com.educycle.reporting.dto;

import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** 运营统计 DTO（09 §3）。金额单位分。 */
public final class StatsDto {

    private StatsDto() {
    }

    /** 后台概览（09 §3.1）：各计数为当前时刻快照。 */
    public record OverviewResponse(
            long pendingVerifications,
            long pendingItems,
            long pendingDemands,
            long openCases,
            long pendingAppeals,
            long overduePendingOrders,
            long newOrders24h,
            long activeItems) {
    }

    /** 转化漏斗（09 §3.2）：同一发布批次 + 当前观察截止，不把不同时间窗总量相除。 */
    public record FunnelResponse(
            FunnelBatch batch,
            long itemsPublished,
            long itemsApproved,
            long consultations,
            long ordersCreated,
            long ordersAccepted,
            long handoversDone,
            Map<String, Long> completed) {
    }

    public record FunnelBatch(String from, String to, long itemsInBatch) {
    }

    /** 汇总统计（09 §3.3）。 */
    public record SummaryResponse(
            SummaryPeriod period,
            SummaryUsers users,
            SummaryOrders orders,
            SummaryAmounts amounts,
            SummaryCycleHours avgCycleHours,
            SummaryPlatform platform,
            SummaryDisputes disputes,
            SummaryReviews reviews,
            SummaryAi ai) {
    }

    public record SummaryPeriod(String from, String to) {
    }

    /** 平台用户（累计口径，不随区间变化）：registered 含未认证，verified 为已认证。 */
    public record SummaryUsers(long registered, long verified) {
    }

    public record SummaryOrders(long created, long completedSale, long completedRental) {
    }

    public record SummaryAmounts(
            long saleAmountCents,
            long rentAmountCents,
            /** 确认租金 ÷ 计费天数合计；无租赁完成单为 null。 */
            Long avgDailyRentCents) {
    }

    public record SummaryCycleHours(
            /** 商品上架至首次完成出售交易的平均小时数；无样本为 null。 */
            Long sale,
            /** 商品上架至首次完成租赁交易的平均小时数；无样本为 null。 */
            Long firstRental) {
    }

    public record SummaryPlatform(long serviceIncomeCents, long serviceCostCents, long serviceNetCents) {
    }

    /** rate 为 null 表示批次内无订单。 */
    public record SummaryDisputes(long count, Double rate) {
    }

    public record SummaryReviews(long count, Double avgScore, Map<String, Long> distribution) {
    }

    /** 采纳口径（用户在 AI 草稿基础上未改动核心字段即提交）由 10 模块回写，当前计 0。 */
    public record SummaryAi(long calls, Double successRate, Long avgDurationMs, long adoptions) {
    }

    /** 单件资产周转（09 §3.4）：收益归属物主；未售出时 sale 为 null，合计仅含租金。 */
    public record ItemLifecycleResponse(
            @JsonSerialize(using = ToStringSerializer.class) String itemId,
            List<LifecycleRental> rentals,
            LifecycleSale sale,
            long totalRentDays,
            long totalRentCents,
            long lifecycleTotalCents) {
    }

    public record LifecycleRental(String orderNo, long rentDays, long rentCents, Instant completedAt) {
    }

    public record LifecycleSale(String orderNo, long amountCents, Instant completedAt) {
    }
}
