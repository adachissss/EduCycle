package com.educycle.demand.controller;

import com.educycle.demand.dto.DemandDto;
import com.educycle.demand.service.DemandContactService;
import com.educycle.demand.service.DemandService;
import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 学生端求租需求（08 §2.1/§4）。 */
@Validated
@RestController
@RequestMapping("/api/v1/demands")
public class DemandController {

    private final DemandService demandService;
    private final DemandContactService contactService;

    public DemandController(DemandService demandService, DemandContactService contactService) {
        this.demandService = demandService;
        this.contactService = contactService;
    }

    /** 需求列表：仅 ACTIVE 且未过期。 */
    @GetMapping
    public PageResponse<DemandDto.ListItem> list(
            @RequestParam(name = "categoryId", required = false) Long categoryId,
            @RequestParam(name = "keyword", required = false) String keyword,
            @Valid PageQuery query) {
        return demandService.listPage(categoryId, keyword, query);
    }

    /** 发布需求：submit=true 进审核，否则草稿。 */
    @PostMapping
    public ResponseEntity<DemandDto.CreateResponse> publish(
            @Valid @RequestBody DemandDto.CreateRequest req) {
        return ResponseEntity.status(201)
                .body(demandService.publish(CurrentUser.require().id(), req));
    }

    /** 我的需求（含驳回原因）。 */
    @GetMapping("/mine")
    public PageResponse<DemandDto.DetailResponse> mine(
            @RequestParam(name = "status", required = false) String status,
            @Valid PageQuery query) {
        return demandService.myPage(CurrentUser.require().id(), status, query);
    }

    /** 候选商品（规则匹配）：硬条件过滤 + 软条件提示。 */
    @GetMapping("/{id}/matches")
    public DemandDto.MatchResponse matches(@PathVariable("id") long id) {
        return demandService.matches(id);
    }

    /** 物主主动联系求租者：建立/复用商品会话；已有联系记录返回原会话（200）。 */
    @PostMapping("/{id}/contact")
    public ResponseEntity<DemandDto.ContactResponse> contact(
            @PathVariable("id") long id,
            @Valid @RequestBody DemandDto.ContactRequest req) {
        DemandContactService.ContactResult result =
                contactService.contact(CurrentUser.require().id(), id, req);
        return ResponseEntity.status(result.created() ? 201 : 200).body(result.response());
    }

    /** 需求回应列表：发布者与后台可见。 */
    @GetMapping("/{id}/contacts")
    public List<DemandDto.ContactItem> contacts(@PathVariable("id") long id) {
        var user = CurrentUser.require();
        return contactService.contacts(user.id(), id, user.isBackend());
    }

    @GetMapping("/{id}")
    public DemandDto.DetailResponse detail(@PathVariable("id") long id) {
        return demandService.detail(CurrentUser.require().id(), id);
    }

    /** 修改：DRAFT 保持草稿；ACTIVE 回到 PENDING 重新审核。 */
    @PatchMapping("/{id}")
    public DemandDto.CreateResponse patch(@PathVariable("id") long id,
                                          @Valid @RequestBody DemandDto.CreateRequest req) {
        return demandService.patch(CurrentUser.require().id(), id, req);
    }

    @PostMapping("/{id}/submit")
    public DemandDto.CreateResponse submit(@PathVariable("id") long id) {
        return demandService.submit(CurrentUser.require().id(), id);
    }

    /** 关闭需求；{resolved: true} 表示已满足并解决。 */
    @PostMapping("/{id}/close")
    public DemandDto.CreateResponse close(@PathVariable("id") long id,
                                          @RequestBody(required = false) DemandDto.CloseRequest req) {
        return demandService.close(CurrentUser.require().id(), id,
                req == null ? null : req.resolved());
    }
}
