package com.educycle.reporting.service;

import java.time.LocalDate;

/**
 * 运营统计汇总 CSV 导出（09 §3.3）：指标/数值两列，金额转元、比率转百分比，
 * UTF-8 带 BOM、CRLF 换行、公式注入转义。
 */
public interface StatsExportService {

    record Export(byte[] bytes, String filename) {
    }

    Export exportSummary(long actorId, LocalDate from, LocalDate to, boolean includeDemo);
}
