package com.educycle.demand.controller;

import com.educycle.demand.dto.DemandDto;
import com.educycle.demand.service.DemandService;
import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 公开用户主页：该用户 ACTIVE 且未过期的求租。 */
@RestController
@RequestMapping("/api/v1/users")
public class UserDemandsController {

    private final DemandService service;

    public UserDemandsController(DemandService service) {
        this.service = service;
    }

    @GetMapping("/{id}/demands")
    public PageResponse<DemandDto.ListItem> demands(@PathVariable("id") long id, @Valid PageQuery page) {
        CurrentUser.require();
        return service.publicByPublisher(id, page.toPageable());
    }
}
