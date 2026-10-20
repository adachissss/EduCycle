package com.educycle.account.controller;

import com.educycle.account.dto.AdminVerificationDto;
import com.educycle.account.service.AdminVerificationService;
import com.educycle.account.service.VerificationService;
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

/** 认证审核（02 §2.4，REVIEWER 或 ADMIN）。 */
@RestController
@RequestMapping("/api/v1/admin/verifications")
public class AdminVerificationController {

    private final AdminVerificationService listService;
    private final VerificationService verificationService;

    public AdminVerificationController(AdminVerificationService listService,
                                       VerificationService verificationService) {
        this.listService = listService;
        this.verificationService = verificationService;
    }

    /** 待审列表。 */
    @GetMapping
    public PageResponse<AdminVerificationDto.Item> list(@RequestParam(required = false) String status,
                                                        @Valid PageQuery page) {
        return PageResponse.of(listService.listPending(page.toPageable()).getContent(),
                page.getPage(), page.getSize(), listService.listPending(page.toPageable()).getTotalElements());
    }

    /** 通过：同事务更新记录 + 用户认证状态 + 通知 + 审计。 */
    @PostMapping("/{id}/approve")
    public void approve(@PathVariable Long id) {
        verificationService.approve(id, CurrentUser.require().id());
    }

    /** 驳回：reason 必填。 */
    @PostMapping("/{id}/reject")
    public void reject(@PathVariable Long id, @Valid @RequestBody AdminVerificationDto.RejectRequest request) {
        verificationService.reject(id, request.reason(), CurrentUser.require().id());
    }
}
