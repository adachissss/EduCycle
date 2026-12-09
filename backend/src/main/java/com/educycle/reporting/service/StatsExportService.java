package com.educycle.reporting.service;

import com.educycle.infrastructure.audit.AuditActions;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.reporting.dto.StatsDto;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 运营统计汇总 CSV 导出（09 §3.3）：指标/数值两列，金额转元、比率转百分比，
 * UTF-8 带 BOM、CRLF 换行、公式注入转义。
 */
@Service
public class StatsExportService {

    private static final char[] FORMULA_PREFIXES = {'=', '+', '-', '@'};

    private final StatsService statsService;
    private final AuditService auditService;

    public StatsExportService(StatsService statsService, AuditService auditService) {
        this.statsService = statsService;
        this.auditService = auditService;
    }

    public record Export(byte[] bytes, String filename) {
    }

    @Transactional
    public Export exportSummary(long actorId, LocalDate from, LocalDate to, boolean includeDemo) {
        StatsDto.SummaryResponse s = statsService.summary(from, to, includeDemo);
        List<String> rows = new ArrayList<>();
        rows.add(join("指标", "数值"));
        rows.add(join("统计区间起", s.period().from()));
        rows.add(join("统计区间止", s.period().to()));
        rows.add(join("注册用户", String.valueOf(s.users().registered())));
        rows.add(join("已认证用户", String.valueOf(s.users().verified())));
        rows.add(join("创建订单", String.valueOf(s.orders().created())));
        rows.add(join("完成出售订单", String.valueOf(s.orders().completedSale())));
        rows.add(join("完成租赁订单", String.valueOf(s.orders().completedRental())));
        rows.add(join("出售成交额（元）", yuan(s.amounts().saleAmountCents())));
        rows.add(join("租赁租金（元）", yuan(s.amounts().rentAmountCents())));
        rows.add(join("平均日租金（元/天）",
                s.amounts().avgDailyRentCents() == null ? "" : yuan(s.amounts().avgDailyRentCents())));
        rows.add(join("出售平均周期（天）", days(s.avgCycleHours().sale())));
        rows.add(join("首次租赁平均周期（天）", days(s.avgCycleHours().firstRental())));
        rows.add(join("服务收入（元）", yuan(s.platform().serviceIncomeCents())));
        rows.add(join("服务成本（元）", yuan(s.platform().serviceCostCents())));
        rows.add(join("服务净额（元）", yuan(s.platform().serviceNetCents())));
        rows.add(join("纠纷数", String.valueOf(s.disputes().count())));
        rows.add(join("纠纷率", pct(s.disputes().rate())));
        rows.add(join("评价数", String.valueOf(s.reviews().count())));
        rows.add(join("平均评分",
                s.reviews().avgScore() == null ? "" : String.format(Locale.ROOT, "%.1f", s.reviews().avgScore())));
        Map<String, Long> dist = s.reviews().distribution();
        for (int star = 5; star >= 1; star--) {
            rows.add(join(star + "星评价", String.valueOf(dist.getOrDefault(String.valueOf(star), 0L))));
        }
        rows.add(join("AI 调用次数", String.valueOf(s.ai().calls())));
        rows.add(join("AI 成功率", pct(s.ai().successRate())));
        rows.add(join("AI 平均耗时（秒）",
                s.ai().avgDurationMs() == null ? "" : String.format(Locale.ROOT, "%.2f", s.ai().avgDurationMs() / 1000.0)));
        rows.add(join("AI 建议采纳", String.valueOf(s.ai().adoptions())));

        byte[] bytes = csv(rows).getBytes(StandardCharsets.UTF_8);
        String filename = "educycle-summary-" + from + "-" + to + ".csv";
        auditService.record(actorId, AuditActions.REPORT_EXPORT, "report", null, null,
                Map.of("from", from.toString(), "to", to.toString(), "includeDemo", includeDemo));
        return new Export(bytes, filename);
    }

    // ---------- 格式化与 CSV ----------

    private static String yuan(long cents) {
        return String.format(Locale.ROOT, "%.2f", cents / 100.0);
    }

    private static String days(Long hours) {
        return hours == null ? "" : String.format(Locale.ROOT, "%.1f", hours / 24.0);
    }

    private static String pct(Double rate) {
        return rate == null ? "" : String.format(Locale.ROOT, "%.1f%%", rate * 100);
    }

    private static String join(String... values) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(cell(values[i]));
        }
        return sb.toString();
    }

    /** 单元格：=、+、-、@ 开头前置 ' 防公式注入；含分隔符/引号/换行加引号转义。 */
    static String cell(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        String s = value;
        char first = s.charAt(0);
        for (char c : FORMULA_PREFIXES) {
            if (c == first) {
                s = "'" + s;
                break;
            }
        }
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            s = "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    private static String csv(List<String> rows) {
        StringBuilder sb = new StringBuilder();
        // UTF-8 BOM，Excel 正确识别中文
        sb.append('\uFEFF');
        for (String row : rows) {
            sb.append(row).append("\r\n");
        }
        return sb.toString();
    }
}
