package com.educycle.infrastructure.web;

import org.springframework.data.domain.Page;

import java.util.List;

/** 统一分页响应（00-overview §4：{items, page, size, total}）。 */
public record PageResponse<T>(List<T> items, int page, int size, long total) {

    public static <T> PageResponse<T> of(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements());
    }

    public static <T> PageResponse<T> of(List<T> items, int page, int size, long total) {
        return new PageResponse<>(items, page, size, total);
    }
}
