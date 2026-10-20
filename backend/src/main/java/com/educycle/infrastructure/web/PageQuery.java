package com.educycle.infrastructure.web;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.regex.Pattern;

/** 分页查询参数（00-overview §4：page 从 0 起，size 默认 20、最大 100）。 */
public class PageQuery {

    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;

    @Min(0)
    public int page;

    @Min(1)
    @Max(MAX_SIZE)
    public int size = DEFAULT_SIZE;

    public PageQuery() {
    }

    public PageQuery(int page, int size) {
        this.page = Math.max(0, page);
        this.size = size <= 0 ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
    }

    public Pageable toPageable() {
        return PageRequest.of(page, size);
    }

    public int getPage() {
        return page;
    }

    public int getSize() {
        return size;
    }

    /** 时间范围参数校验：ISO-8601（带 T 的 datetime 或 yyyy-MM-dd）。 */
    public static void validateIso(String value, String name) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (!Pattern.matches("\\d{4}-\\d{2}-\\d{2}(T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?(Z|[+-]\\d{2}:\\d{2})?)?", value)) {
            throw new IllegalArgumentException(name + " 时间格式应为 ISO-8601");
        }
    }
}
