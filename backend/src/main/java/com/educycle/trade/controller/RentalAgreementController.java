package com.educycle.trade.controller;

import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.trade.dto.OrderDto;
import com.educycle.trade.dto.RentalAgreementDto;
import com.educycle.trade.service.RentalAgreementService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 租赁约定（05 §3.5）：商品会话中的试算、提交与记录查询。 */
@RestController
@RequestMapping("/api/v1/conversations/{conversationId}")
public class RentalAgreementController {

    private final RentalAgreementService service;

    public RentalAgreementController(RentalAgreementService service) {
        this.service = service;
    }

    @PostMapping("/rental-agreements/quote")
    public OrderDto.QuoteResponse quote(@PathVariable("conversationId") long conversationId,
                                        @RequestBody RentalAgreementDto.QuoteRequest request) {
        return service.quote(CurrentUser.require().id(), conversationId, request);
    }

    @PostMapping("/rental-agreements")
    public OrderDto.CreateResponse submit(@PathVariable("conversationId") long conversationId,
                                          @RequestBody RentalAgreementDto.SubmitRequest request) {
        return service.submit(CurrentUser.require().id(), conversationId, request);
    }

    /** 约定记录（标准分页）+ 当前待确认约定。 */
    @GetMapping("/rental-agreements")
    public RentalAgreementDto.ListResponse list(@PathVariable("conversationId") long conversationId,
                                                @Valid PageQuery page) {
        return service.list(CurrentUser.require().id(), conversationId, page);
    }
}
