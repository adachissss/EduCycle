package com.educycle.reporting.controller;

import com.educycle.reporting.dto.StatsDto;
import com.educycle.reporting.service.StatsService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/** 运营统计（09 §3，REVIEWER 或 ADMIN；安全层统一鉴权）。 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminStatsController {

    private final StatsService statsService;

    public AdminStatsController(StatsService statsService) {
        this.statsService = statsService;
    }

    /** 后台首页待办快照。 */
    @GetMapping("/overview")
    public StatsDto.OverviewResponse overview() {
        return statsService.overview();
    }

    /** 转化漏斗：同一发布批次 + 当前观察截止。 */
    @GetMapping("/reports/funnel")
    public StatsDto.FunnelResponse funnel(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return statsService.funnel(from, to);
    }

    /** 汇总统计：默认剔除演示账号，includeDemo=true 显式计入。 */
    @GetMapping("/reports/summary")
    public StatsDto.SummaryResponse summary(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "includeDemo", required = false, defaultValue = "false")
            boolean includeDemo) {
        return statsService.summary(from, to, includeDemo);
    }

    /** 单件资产周转：收益归属物主。 */
    @GetMapping("/reports/item-lifecycle")
    public StatsDto.ItemLifecycleResponse itemLifecycle(
            @RequestParam("itemId") long itemId) {
        return statsService.itemLifecycle(itemId);
    }
}
