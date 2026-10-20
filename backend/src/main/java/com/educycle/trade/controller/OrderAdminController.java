package com.educycle.trade.controller;

import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.trade.dto.OrderAdminDto;
import com.educycle.trade.dto.OrderDto;
import com.educycle.trade.service.TradeAdminService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/** 后台订单管理（05 §3.7）。 */
@Validated
@RestController
@RequestMapping("/api/v1/admin/orders")
public class OrderAdminController {

    private final TradeAdminService adminService;

    public OrderAdminController(TradeAdminService adminService) {
        this.adminService = adminService;
    }

    @GetMapping
    public PageResponse<OrderAdminDto.ListItem> list(
            @RequestParam(required = false) String stage,
            @RequestParam(required = false) String orderType,
            @RequestParam(required = false) Boolean dispute,
            @RequestParam(required = false) Long buyerId,
            @RequestParam(required = false) Long ownerId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant createdFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant createdTo,
            @Valid PageQuery page) {
        return adminService.list(stage, orderType, dispute, buyerId, ownerId,
                createdFrom, createdTo, page);
    }

    @GetMapping("/{id}")
    public OrderDto.DetailResponse detail(@PathVariable("id") long id) {
        return adminService.detail(id);
    }

    @PostMapping("/{id}/abnormal-close")
    public java.util.Map<String, Object> abnormalClose(
            @PathVariable("id") long id,
            @Valid @RequestBody OrderAdminDto.AbnormalCloseRequest request) {
        adminService.abnormalClose(CurrentUser.require(), id, request);
        return java.util.Map.of("ok", true);
    }
}
