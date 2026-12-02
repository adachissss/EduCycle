package com.educycle.ledger.service;

import com.educycle.infrastructure.audit.AuditActions;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.ledger.dto.LedgerDto;
import com.educycle.ledger.repository.ServiceLedgerRepository;
import com.educycle.ledger.repository.ServiceLedgerRepository.FundRow;
import com.educycle.ledger.repository.ServiceLedgerRepository.OrderRow;
import com.educycle.ledger.repository.ServiceLedgerRepository.ServiceRow;
import com.educycle.trade.domain.FundType;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.educycle.infrastructure.persistence.DatabaseTime.fromUtc;

/**
 * 台账导出（07 §2.2）：三类 CSV 金额各自分列、默认脱敏、演示标记、
 * 公式注入转义、CRLF 换行、UTF-8 带 BOM、单次上限 10000 行。
 */
@Service
public class LedgerExportService {

    static final int MAX_ROWS = 10_000;
    private static final char[] FORMULA_PREFIXES = {'=', '+', '-', '@'};
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final ServiceLedgerRepository ledgerRepository;
    private final AuditService auditService;

    public LedgerExportService(ServiceLedgerRepository ledgerRepository, AuditService auditService) {
        this.ledgerRepository = ledgerRepository;
        this.auditService = auditService;
    }

    public record Export(byte[] bytes, String filename) {
    }

    // 审计写入需要可写事务
    @Transactional
    public Export export(long actorId, String type, LocalDate from, LocalDate to,
                         String fundType, String orderNo, String settlement, Boolean confirmed,
                         String orderType, String stage) {
        LedgerService.Window window = LedgerService.window(from, to);
        String normalized = type == null ? "" : type.trim().toUpperCase(java.util.Locale.ROOT);
        List<String> rows = switch (normalized) {
            case "FUNDS" -> fundsRows(window.from(), window.to(), fundType, orderNo,
                    settlement, Boolean.TRUE.equals(confirmed));
            case "SERVICE" -> serviceRows(window.from(), window.to());
            case "ORDERS" -> orderRows(window.from(), window.to(), orderType, stage);
            default -> throw new BizException(ErrorCode.VALIDATION_ERROR,
                    "type 取值应为 FUNDS、SERVICE 或 ORDERS");
        };
        long total = rows.size() - 1;
        if (total > MAX_ROWS) {
            throw new BizException(ErrorCode.VALIDATION_ERROR,
                    "导出范围超过 " + MAX_ROWS + " 行，请缩小时间范围");
        }
        byte[] bytes = csv(rows).getBytes(StandardCharsets.UTF_8);
        String filename = "educycle-" + normalized + "-" + from + "-" + to + ".csv";
        auditService.record(actorId, AuditActions.LEDGER_EXPORT, "ledger", null, null,
                Map.of("type", normalized, "from", from.toString(), "to", to.toString(),
                        "rows", total));
        return new Export(bytes, filename);
    }

    // ---------- 三类导出列定义（金额各自分列，不合并求和） ----------

    private List<String> fundsRows(Instant from, Instant to, String fundType, String orderNo,
                                   String settlement, boolean confirmed) {
        List<String> rows = new ArrayList<>();
        rows.add(header("订单号", "款项类型", "金额（分）", "付款人", "收款人",
                "结算方式", "收取时点", "声明时间", "确认时间", "备注", "演示标记"));
        Page<FundRow> page = ledgerRepository.fundsPage(from, to, fundType, orderNo, settlement,
                confirmed, PageRequest.of(0, MAX_ROWS + 1));
        for (FundRow r : page.getContent()) {
            rows.add(join(r.getOrderNo(), fundTypeName(r.getFundType()),
                    String.valueOf(r.getAmountCents()), mask(r.getPayerNickname()),
                    mask(r.getPayeeNickname()), r.getSettlement(), dueName(r.getDueContext()),
                    iso(fromUtc(r.getPayerDeclaredAt())), iso(fromUtc(r.getPayeeConfirmedAt())),
                    orEmpty(r.getNote()), demo(r.isDemo())));
        }
        return rows;
    }

    private List<String> serviceRows(Instant from, Instant to) {
        List<String> rows = new ArrayList<>();
        rows.add(header("日期", "服务项目", "方向", "金额（分）", "关联订单号",
                "提供者", "收款人", "确认人", "备注", "演示标记"));
        Page<ServiceRow> page = ledgerRepository.servicePage(from, to, null,
                PageRequest.of(0, MAX_ROWS + 1));
        for (ServiceRow r : page.getContent()) {
            rows.add(join(isoDate(fromUtc(r.getCreatedAt())), orEmpty(r.getItemName()),
                    "INCOME".equals(r.getDirection()) ? "收入" : "支出",
                    String.valueOf(r.getAmountCents()), orEmpty(r.getOrderNo()),
                    mask(r.getProviderNickname()), mask(r.getPayeeNickname()),
                    mask(r.getConfirmedByNickname()), orEmpty(r.getNote()), demo(r.isDemo())));
        }
        return rows;
    }

    private List<String> orderRows(Instant from, Instant to, String orderType, String stage) {
        List<String> rows = new ArrayList<>();
        rows.add(header("订单号", "类型", "阶段", "创建时间", "完成时间",
                "买方昵称", "物主昵称", "货款租金金额（分）", "押金（分）", "服务费（分）", "演示标记"));
        Page<OrderRow> page = ledgerRepository.ordersPage(from, to, orderType, stage,
                PageRequest.of(0, MAX_ROWS + 1));
        for (OrderRow r : page.getContent()) {
            rows.add(join(r.getOrderNo(), "SALE".equals(r.getOrderType()) ? "出售" : "租赁",
                    r.getStage(), iso(fromUtc(r.getCreatedAt())), iso(fromUtc(r.getCompletedAt())),
                    mask(r.getBuyerNickname()), mask(r.getOwnerNickname()),
                    String.valueOf(r.getTradeAmountCents()), String.valueOf(r.getDepositCents()),
                    String.valueOf(r.getServiceFeeCents()), demo(r.isDemo())));
        }
        return rows;
    }

    // ---------- CSV 规则 ----------

    /** BOM + CRLF 换行。 */
    private static String csv(List<String> rows) {
        StringBuilder sb = new StringBuilder("\uFEFF");
        for (String line : rows) {
            sb.append(line).append("\r\n");
        }
        return sb.toString();
    }

    private static String header(String... cols) {
        return join(cols);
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
        if (value == null) {
            return "";
        }
        String s = value;
        if (s.isEmpty()) {
            return "";
        }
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

    /** 姓名脱敏：中间字符置 *（单字保留，两字留首字）。 */
    static String mask(String name) {
        if (name == null || name.length() <= 1) {
            return name == null ? "" : name;
        }
        if (name.length() == 2) {
            return name.charAt(0) + "*";
        }
        return name.charAt(0) + "*".repeat(name.length() - 2) + name.charAt(name.length() - 1);
    }

    private static String fundTypeName(String type) {
        try {
            return switch (FundType.valueOf(type)) {
                case SALE_PAYMENT -> "货款";
                case RENT -> "租金";
                case DEPOSIT -> "押金";
                case DEPOSIT_RETURN -> "退押金";
                case SERVICE_FEE -> "服务费";
                case ADJUSTMENT -> "调整";
            };
        } catch (IllegalArgumentException e) {
            return type;
        }
    }

    private static String dueName(String due) {
        return "AT_RETURN".equals(due) ? "归还时" : "交接时";
    }

    private static String iso(Instant instant) {
        return instant == null ? "" : instant.toString();
    }

    private static String isoDate(Instant instant) {
        return instant == null ? "" : instant.atZone(ZONE).toLocalDate().toString();
    }

    private static String orEmpty(String s) {
        return s == null ? "" : s;
    }

    private static String demo(boolean demo) {
        return demo ? "yes" : "";
    }
}
