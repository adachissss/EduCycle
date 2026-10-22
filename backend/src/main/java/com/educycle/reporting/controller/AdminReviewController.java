package com.educycle.reporting.controller;

import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.reporting.dto.ReviewDto;
import com.educycle.reporting.service.AdminReviewService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 后台评价治理（09 §2.2，REVIEWER 或 ADMIN；安全层统一鉴权）。 */
@RestController
@RequestMapping("/api/v1/admin/reviews")
public class AdminReviewController {

    private final AdminReviewService adminReviewService;

    public AdminReviewController(AdminReviewService adminReviewService) {
        this.adminReviewService = adminReviewService;
    }

    @GetMapping
    public ReviewDto.AdminReviewPage list(
            @RequestParam(name = "status", required = false) String status,
            @Valid PageQuery query) {
        return adminReviewService.listPage(status, query);
    }

    @PostMapping("/{id}/hide")
    public Map<String, String> hide(@PathVariable("id") long id,
                                    @Valid @RequestBody ReviewDto.HideRequest req) {
        return Map.of("status", adminReviewService.hide(CurrentUser.require().id(), id, req.reason()));
    }

    @PostMapping("/{id}/show")
    public Map<String, String> show(@PathVariable("id") long id) {
        return Map.of("status", adminReviewService.show(CurrentUser.require().id(), id));
    }
}
