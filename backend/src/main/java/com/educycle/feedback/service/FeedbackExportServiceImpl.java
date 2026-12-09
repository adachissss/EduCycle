package com.educycle.feedback.service;

import com.educycle.feedback.domain.FeedbackCategory;
import com.educycle.feedback.dto.FeedbackDto.FeedbackView;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.web.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** 反馈 CSV 导出：UTF-8 BOM + CRLF，规则与台账导出一致（公式注入防护 + 引号转义）。 */
@Service("feedbackExportService")
@RequiredArgsConstructor
public class FeedbackExportServiceImpl implements FeedbackExportService {

    private static final int MAX_ROWS = 10_000;
    private static final char[] FORMULA_PREFIXES = {'=', '+', '-', '@'};
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Shanghai"));

    private final FeedbackService feedbacks;

    @Override
    @Transactional(readOnly = true)
    public Export export(CurrentUser admin, FeedbackCategory category, String keyword,
                         LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "导出需指定开始与截止日期");
        }
        List<FeedbackView> rows = feedbacks.rows(admin, category, keyword, from, to, MAX_ROWS + 1);
        if (rows.size() > MAX_ROWS) {
            throw new BizException(ErrorCode.VALIDATION_ERROR,
                    "导出范围超过 " + MAX_ROWS + " 条，请缩小时间范围");
        }
        List<String> lines = new ArrayList<>();
        lines.add(join("编号", "类型", "内容", "提交时间"));
        for (FeedbackView row : rows) {
            lines.add(join(row.id(), categoryName(row.category()), row.content(),
                    TIME.format(row.createdAt())));
        }
        String filename = "educycle-feedback-" + from + "-" + to + ".csv";
        return new Export(csv(lines).getBytes(StandardCharsets.UTF_8), filename);
    }

    private static String categoryName(FeedbackCategory category) {
        return switch (category) {
            case BUG -> "问题反馈";
            case SUGGESTION -> "功能建议";
            case OTHER -> "其他";
        };
    }

    private static String csv(List<String> rows) {
        StringBuilder sb = new StringBuilder("\uFEFF");
        for (String line : rows) {
            sb.append(line).append("\r\n");
        }
        return sb.toString();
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
}
