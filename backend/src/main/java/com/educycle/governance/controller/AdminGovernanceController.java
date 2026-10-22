package com.educycle.governance.controller;

import com.educycle.governance.dto.AppealDto;
import com.educycle.governance.dto.CaseDto;
import com.educycle.governance.dto.SanctionDto;
import com.educycle.governance.service.AppealService;
import com.educycle.governance.service.CaseService;
import com.educycle.governance.service.SanctionService;
import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 后台治理（06 §2.2，REVIEWER 或 ADMIN；安全层统一鉴权）。 */
@Validated
@RestController
@RequestMapping("/api/v1/admin")
public class AdminGovernanceController {

    private final CaseService caseService;
    private final SanctionService sanctionService;
    private final AppealService appealService;

    public AdminGovernanceController(CaseService caseService, SanctionService sanctionService,
                                     AppealService appealService) {
        this.caseService = caseService;
        this.sanctionService = sanctionService;
        this.appealService = appealService;
    }

    // ---------- 案件 ----------

    @GetMapping("/cases")
    public PageResponse<CaseDto.AdminListItem> cases(
            @RequestParam(name = "kind", required = false) String kind,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "reasonType", required = false) String reasonType,
            @Valid PageQuery query) {
        return caseService.adminList(kind, status, reasonType, query);
    }

    @GetMapping("/cases/{id}")
    public CaseDto.AdminDetailResponse caseDetail(@PathVariable("id") long id) {
        return caseService.adminDetail(CurrentUser.require().id(), id);
    }

    @PostMapping("/cases/{id}/process")
    public Map<String, String> process(@PathVariable("id") long id,
                                       @Valid @RequestBody CaseDto.ProcessRequest req) {
        caseService.process(CurrentUser.require().id(), id, req.status(), req.result());
        return Map.of("status", req.status());
    }

    @PostMapping("/cases/{id}/sanction")
    public Map<String, Object> issueSanction(@PathVariable("id") long id,
                                             @Valid @RequestBody CaseDto.IssueSanctionRequest req) {
        List<Long> sanctionIds = sanctionService.issue(CurrentUser.require().id(), id,
                req.level(), req.sanctionTypes(), req.reason(), req.durationDays());
        return Map.of("sanctionIds", sanctionIds);
    }

    // ---------- 处罚 ----------

    @GetMapping("/sanctions")
    public PageResponse<SanctionDto.AdminListItem> sanctions(
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "userId", required = false) Long userId,
            @Valid PageQuery query) {
        return sanctionService.adminList(status, userId, query);
    }

    @PostMapping("/sanctions/{id}/lift")
    public Map<String, String> lift(@PathVariable("id") long id,
                                    @Valid @RequestBody SanctionDto.LiftRequest req) {
        sanctionService.lift(CurrentUser.require().id(), id, req.reason());
        return Map.of("status", "LIFTED");
    }

    // ---------- 申诉 ----------

    @GetMapping("/appeals")
    public PageResponse<AppealDto.AdminListItem> appeals(
            @RequestParam(name = "status", required = false) String status,
            @Valid PageQuery query) {
        return appealService.adminList(status, query);
    }

    @PostMapping("/appeals/{id}/review")
    public Map<String, String> review(@PathVariable("id") long id,
                                      @Valid @RequestBody AppealDto.ReviewRequest req) {
        appealService.review(CurrentUser.require().id(), id, req);
        return Map.of("status", "REVIEWED", "result", req.result());
    }
}
