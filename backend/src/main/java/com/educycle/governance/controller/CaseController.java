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
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 学生端案件/处罚/申诉（06 §2.1）。 */
@Validated
@RestController
@RequestMapping("/api/v1")
public class CaseController {

    private final CaseService caseService;
    private final SanctionService sanctionService;
    private final AppealService appealService;

    public CaseController(CaseService caseService, SanctionService sanctionService,
                          AppealService appealService) {
        this.caseService = caseService;
        this.sanctionService = sanctionService;
        this.appealService = appealService;
    }

    @PostMapping("/cases")
    @ResponseStatus(HttpStatus.CREATED)
    public CaseDto.CreateResponse create(@Valid @RequestBody CaseDto.CreateRequest req) {
        return caseService.create(CurrentUser.require().id(), req);
    }

    @GetMapping("/cases/mine")
    public PageResponse<CaseDto.ListItem> mine(@RequestParam(name = "tab", required = false) String tab,
                                               @Valid PageQuery query) {
        return caseService.mine(CurrentUser.require().id(), tab, query);
    }

    @GetMapping("/cases/{id}")
    public CaseDto.DetailResponse detail(@PathVariable("id") long id) {
        var user = CurrentUser.require();
        return caseService.detail(user.id(), id, user.isBackend());
    }

    @GetMapping("/sanctions/me")
    public SanctionDto.MeResponse sanctionsMe() {
        return sanctionService.me(CurrentUser.require().id());
    }

    @PostMapping("/sanctions/{id}/appeals")
    @ResponseStatus(HttpStatus.CREATED)
    public AppealDto.SubmitResponse appeal(@PathVariable("id") long sanctionId,
                                           @Valid @RequestBody AppealDto.SubmitRequest req) {
        return appealService.submit(CurrentUser.require().id(), sanctionId, req);
    }
}
