package com.educycle.catalog.controller;

import com.educycle.catalog.dto.AdminItemDto;
import com.educycle.catalog.service.AdminItemService;
import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 后台商品（03 §2.2，REVIEWER 或 ADMIN）。 */
@RestController
@RequestMapping("/api/v1/admin/items")
public class AdminItemController {

    private final AdminItemService service;

    public AdminItemController(AdminItemService service) {
        this.service = service;
    }

    /** 后台商品查询：含草稿与驳回。 */
    @GetMapping
    public PageResponse<AdminItemDto.ListItem> list(@RequestParam(required = false) String reviewStatus,
                                                    @RequestParam(required = false) String availability,
                                                    @RequestParam(required = false) Long categoryId,
                                                    @RequestParam(required = false) String keyword,
                                                    @Valid PageQuery page) {
        return service.list(reviewStatus, availability, categoryId, keyword, page.toPageable());
    }

    /** 后台详情：物主信息 + 审核信息 + 关联订单数。 */
    @GetMapping("/{id}")
    public AdminItemDto.Detail detail(@PathVariable("id") Long id) {
        return service.detail(id);
    }

    /** 审核通过：首次通过写 published_at；通知物主；记审计。 */
    @PostMapping("/{id}/approve")
    public void approve(@PathVariable("id") Long id) {
        service.approve(id, CurrentUser.require().id());
    }

    /** 审核驳回：reason 必填；驳回即下架。 */
    @PostMapping("/{id}/reject")
    public void reject(@PathVariable("id") Long id, @Valid @RequestBody AdminItemDto.RejectRequest request) {
        service.reject(id, request.reason(), CurrentUser.require().id());
    }

    /** 违规下架：占用中/租出中 CONFLICT。 */
    @PostMapping("/{id}/takedown")
    public void takedown(@PathVariable("id") Long id, @Valid @RequestBody AdminItemDto.TakedownRequest request) {
        service.takedown(id, request.reason(), CurrentUser.require().id());
    }
}
