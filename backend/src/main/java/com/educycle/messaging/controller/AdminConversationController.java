package com.educycle.messaging.controller;

import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.messaging.dto.ConversationDto;
import com.educycle.messaging.dto.MessageDto;
import com.educycle.messaging.service.ConversationService;
import com.educycle.trade.dto.RentalAgreementDto;
import com.educycle.trade.service.RentalAgreementService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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

/** 会话与消息排查（04 §2.2，REVIEWER 或 ADMIN）。 */
@RestController
@Validated
@RequestMapping("/api/v1/admin")
public class AdminConversationController {

    private final ConversationService conversationService;
    private final RentalAgreementService rentalAgreementService;

    public AdminConversationController(ConversationService conversationService,
                                       RentalAgreementService rentalAgreementService) {
        this.conversationService = conversationService;
        this.rentalAgreementService = rentalAgreementService;
    }

    /** 会话排查列表（kind/participantId 可选过滤，按最近消息时间倒序）。 */
    @GetMapping("/conversations")
    public PageResponse<ConversationDto.AdminListItem> list(@RequestParam(value = "kind", required = false) String kind,
                                                            @RequestParam(value = "participantId", required = false) Long participantId,
                                                            @Valid PageQuery page) {
        return conversationService.adminList(kind, participantId, page.toPageable());
    }

    /** 单会话详情（参与者、关联对象、最近消息）。 */
    @GetMapping("/conversations/{id}")
    public ConversationDto.AdminListItem detail(@PathVariable("id") long id) {
        return conversationService.adminDetail(id);
    }

    /** 商品会话的租赁约定记录（含当前待确认约定）。 */
    @GetMapping("/conversations/{id}/rental-agreements")
    public RentalAgreementDto.ListResponse rentalAgreements(@PathVariable("id") long id, @Valid PageQuery page) {
        return rentalAgreementService.adminList(id, page);
    }

    /** 消息原文（含 HIDDEN，倒序翻页）。 */
    @GetMapping("/conversations/{id}/messages")
    public MessageDto.MessagePage messages(
            @PathVariable("id") long id,
            @RequestParam(value = "beforeId", required = false) Long beforeId,
            @RequestParam(value = "limit", defaultValue = "20") @Min(1) @Max(50) int limit) {
        return conversationService.adminMessages(id, beforeId, limit);
    }

    /** 隐藏消息（记审计）。 */
    @PostMapping("/messages/{id}/hide")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void hide(@PathVariable("id") long id, @Valid @RequestBody MessageDto.HideRequest request) {
        conversationService.hideMessage(id, request.reason(), CurrentUser.require().id());
    }

    /** 恢复显示（记审计）。 */
    @PostMapping("/messages/{id}/show")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void show(@PathVariable("id") long id) {
        conversationService.showMessage(id, CurrentUser.require().id());
    }
}
