package com.educycle.infrastructure.web;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/** 分页查询参数（00-overview §4：page 从 0 起，size 默认 20、最大 100）。 */
public class PageQuery {

    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;

    @Min(0)
    private int page;

    @Min(1)
    @Max(MAX_SIZE)
    private int size = DEFAULT_SIZE;

    public PageQuery() {
    }

    public PageQuery(int page, int size) {
        this.page = Math.max(0, page);
        this.size = size <= 0 ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
    }

    public Pageable toPageable() {
        // 防御性钳制：即使绑定层被绕过（如 @Valid 缺失），也不允许越界
        int p = Math.max(0, page);
        int sz = size <= 0 ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
        return PageRequest.of(p, sz);
    }

    public int getPage() {
        return page;
    }

    public void setPage(int page) {
        this.page = Math.max(0, page);
    }

    public int getSize() {
        return size;
    }

    public void setSize(int size) {
        this.size = size <= 0 ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
    }
}
