package com.educycle.demand.controller;

import com.educycle.demand.dto.DemandDto;
import com.educycle.demand.service.AdminDemandService;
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

import java.util.Map;

/** 后台求租审核（08 §2.2，REVIEWER 或 ADMIN；安全层统一鉴权）。 */
@RestController
@RequestMapping("/api/v1/admin/demands")
public class AdminDemandController {

    private final AdminDemandService adminDemandService;

    public AdminDemandController(AdminDemandService adminDemandService) {
        this.adminDemandService = adminDemandService;
    }

    @GetMapping
    public PageResponse<DemandDto.AdminListItem> list(
            @RequestParam(name = "status", required = false) String status,
            @Valid PageQuery query) {
        return adminDemandService.listPage(status, query);
    }

    /** 审核详情（09 §3.6 Drawer）：全量字段 + 审核信息，不限状态。 */
    @GetMapping("/{id}")
    public DemandDto.AdminDetailResponse detail(@PathVariable("id") long id) {
        return adminDemandService.detail(id);
    }

    @PostMapping("/{id}/approve")
    public Map<String, String> approve(@PathVariable("id") long id) {
        return Map.of("status", adminDemandService.approve(CurrentUser.require().id(), id));
    }

    @PostMapping("/{id}/reject")
    public Map<String, String> reject(@PathVariable("id") long id,
                                      @Valid @RequestBody DemandDto.RejectRequest req) {
        return Map.of("status", adminDemandService.reject(CurrentUser.require().id(), id, req.reason()));
    }

    @PostMapping("/{id}/close")
    public Map<String, String> close(@PathVariable("id") long id,
                                     @RequestBody(required = false) DemandDto.RejectRequest req) {
        return Map.of("status", adminDemandService.close(CurrentUser.require().id(), id,
                req == null ? null : req.reason()));
    }
}
