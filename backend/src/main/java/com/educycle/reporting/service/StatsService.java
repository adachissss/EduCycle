package com.educycle.reporting.service;

import com.educycle.reporting.dto.StatsDto;

import java.time.LocalDate;
import java.time.ZoneId;

/**
 * 运营统计（09 §3）：读取事实数据，全部为显式 SQL 聚合，指标与表一一对应可追溯。
 * 演示账号（app_user.is_demo）默认不计入汇总统计，includeDemo=true 时显式计入。
 */
public interface StatsService {

    /** 统计使用的业务时区。 */
    ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    StatsDto.OverviewResponse overview();

    /**
     * 批次口径：统计期内发布商品为同一批次，关联其商品/会话/订单，观察截止为当前时间。
     * consultations = 批次商品上存在有效消息（VISIBLE）的 ITEM 会话数，同一会话不重复累计。
     */
    StatsDto.FunnelResponse funnel(LocalDate from, LocalDate to);

    StatsDto.SummaryResponse summary(LocalDate from, LocalDate to, boolean includeDemo);

    StatsDto.ItemLifecycleResponse itemLifecycle(long itemId);
}
