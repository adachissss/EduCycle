package com.educycle.trade.controller;

import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.trade.dto.TradeAgreementDto;
import com.educycle.trade.service.TradeAgreementService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 交易约定接口（05 §3.5）：卖家在商品会话发送出售/租赁约定，双方协商编辑并确认。 */
@RestController
@RequestMapping("/api/v1/conversations")
public class TradeAgreementController {

    private final TradeAgreementService agreementService;

    public TradeAgreementController(TradeAgreementService agreementService) {
        this.agreementService = agreementService;
    }

    /** 卖家发送交易约定（不占用商品）。 */
    @PostMapping("/{id}/agreements")
    public TradeAgreementDto.Summary send(@PathVariable("id") long conversationId,
                                          @Valid @RequestBody TradeAgreementDto.SendRequest request) {
        return agreementService.send(CurrentUser.require().id(), conversationId, request);
    }

    /** 参与者修改协商字段（携带当前 revision；清空双方确认）。 */
    @PatchMapping("/{id}/agreements/{agreementId}")
    public TradeAgreementDto.Summary edit(@PathVariable("id") long conversationId,
                                          @PathVariable("agreementId") long agreementId,
                                          @Valid @RequestBody TradeAgreementDto.EditRequest request) {
        return agreementService.edit(CurrentUser.require().id(), conversationId, agreementId, request);
    }

    /** 会话约定记录（参与者）+ 当前待双方确认的约定。 */
    @GetMapping("/{id}/agreements")
    public TradeAgreementDto.ListResponse list(@PathVariable("id") long conversationId,
                                               @Valid PageQuery page) {
        return agreementService.list(CurrentUser.require().id(), conversationId, page);
    }
}
