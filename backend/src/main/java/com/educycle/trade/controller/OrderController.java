package com.educycle.trade.controller;

import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.trade.dto.FundDto;
import com.educycle.trade.dto.HandoverDto;
import com.educycle.trade.dto.OrderDto;
import com.educycle.trade.service.FundService;
import com.educycle.trade.service.HandoverService;
import com.educycle.trade.service.OrderChangeService;
import com.educycle.trade.service.TradeOrderService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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

/** 订单接口（05 §2）：试算、创建、列表、详情、接受/拒绝/撤回、变更、交接、款项。 */
@Validated
@RestController
@RequestMapping("/api/v1")
public class OrderController {

    private final TradeOrderService orderService;
    private final OrderChangeService changeService;
    private final HandoverService handoverService;
    private final FundService fundService;

    public OrderController(TradeOrderService orderService,
                           OrderChangeService changeService,
                           HandoverService handoverService,
                           FundService fundService) {
        this.orderService = orderService;
        this.changeService = changeService;
        this.handoverService = handoverService;
        this.fundService = fundService;
    }

    // ---------- 试算与创建 ----------

    @PostMapping("/orders/quote")
    public OrderDto.QuoteResponse quote(@Valid @RequestBody OrderDto.QuoteRequest request) {
        return orderService.quote(CurrentUser.require().id(), request);
    }

    @PostMapping("/orders")
    public OrderDto.CreateResponse create(@Valid @RequestBody OrderDto.CreateRequest request) {
        return orderService.create(CurrentUser.require().id(), request);
    }

    // ---------- 查询 ----------

    @GetMapping("/orders")
    public PageResponse<OrderDto.ListItem> list(@RequestParam(required = false) String tab,
                                                @RequestParam(required = false) String stage,
                                                @Valid PageQuery page) {
        return orderService.list(CurrentUser.require().id(), tab, stage, page);
    }

    @GetMapping("/orders/{id}")
    public OrderDto.DetailResponse detail(@PathVariable("id") long id) {
        var user = CurrentUser.require();
        return orderService.detail(user.id(), id, user.isBackend());
    }

    // ---------- 响应 ----------

    @PostMapping("/orders/{id}/accept")
    public Map<String, Object> accept(@PathVariable("id") long id) {
        orderService.accept(CurrentUser.require().id(), id);
        return Map.of("ok", true);
    }

    @PostMapping("/orders/{id}/reject")
    public Map<String, Object> reject(@PathVariable("id") long id,
                                      @Valid @RequestBody RejectRequest request) {
        orderService.reject(CurrentUser.require().id(), id, request.reason());
        return Map.of("ok", true);
    }

    @PostMapping("/orders/{id}/withdraw")
    public Map<String, Object> withdraw(@PathVariable("id") long id) {
        orderService.withdraw(CurrentUser.require().id(), id);
        return Map.of("ok", true);
    }

    // ---------- 变更 ----------

    @PostMapping("/orders/changes")
    public Map<String, Object> proposeChange(@Valid @RequestBody ChangeRequest request) {
        changeService.propose(CurrentUser.require().id(), request.orderId(),
                request.changeType(), request.proposal());
        return Map.of("ok", true);
    }

    @PostMapping("/orders/changes/{id}/accept")
    public Map<String, Object> acceptChange(@PathVariable("id") long id) {
        changeService.accept(CurrentUser.require().id(), id);
        return Map.of("ok", true);
    }

    @PostMapping("/orders/changes/{id}/reject")
    public Map<String, Object> rejectChange(@PathVariable("id") long id,
                                            @Valid @RequestBody ChangeRejectRequest request) {
        changeService.reject(CurrentUser.require().id(), id, request.reason());
        return Map.of("ok", true);
    }

    @PostMapping("/orders/changes/{id}/withdraw")
    public Map<String, Object> withdrawChange(@PathVariable("id") long id) {
        changeService.withdraw(CurrentUser.require().id(), id);
        return Map.of("ok", true);
    }

    // ---------- 交接 ----------

    @GetMapping("/orders/{id}/handovers")
    public List<HandoverDto.ListItem> handovers(@PathVariable("id") long id) {
        return handoverService.list(CurrentUser.require().id(), id);
    }

    @GetMapping("/handovers/template")
    public HandoverDto.TemplateResponse handoverTemplate(@RequestParam("orderId") long orderId,
                                                         @RequestParam("kind") String kind) {
        return handoverService.template(CurrentUser.require().id(), orderId, kind);
    }

    @PostMapping("/orders/{id}/handovers")
    public Map<String, Object> submitHandover(@PathVariable("id") long id,
                                              @Valid @RequestBody HandoverDto.SubmitRequest request) {
        handoverService.submit(CurrentUser.require().id(), id, request);
        return Map.of("ok", true);
    }

    @GetMapping("/handovers/{id}")
    public HandoverDto.DetailItem handoverDetail(@PathVariable("id") long id) {
        return handoverService.detail(CurrentUser.require().id(), id);
    }

    @PostMapping("/handovers/{id}/confirm")
    public Map<String, Object> confirmHandover(@PathVariable("id") long id) {
        handoverService.confirm(CurrentUser.require().id(), id);
        return Map.of("ok", true);
    }

    // ---------- 款项 ----------

    @GetMapping("/orders/{id}/funds")
    public List<FundDto.Item> funds(@PathVariable("id") long id) {
        return fundService.list(CurrentUser.require().id(), id);
    }

    @PostMapping("/orders/{id}/funds")
    public FundDto.Item addFund(@PathVariable("id") long id,
                                @Valid @RequestBody FundDto.AddRequest request) {
        return fundService.add(CurrentUser.require().id(), id, request);
    }

    @PostMapping("/funds/{id}/withdraw")
    public Map<String, Object> withdrawFund(@PathVariable("id") long id) {
        fundService.withdraw(CurrentUser.require().id(), id);
        return Map.of("ok", true);
    }

    @PostMapping("/funds/{id}/declare")
    public Map<String, Object> declareFund(@PathVariable("id") long id,
                                           @RequestBody(required = false) FundDto.NoteAction request) {
        fundService.declare(CurrentUser.require().id(), id,
                request == null ? null : request.note());
        return Map.of("ok", true);
    }

    @PostMapping("/funds/{id}/confirm")
    public Map<String, Object> confirmFund(@PathVariable("id") long id,
                                           @RequestBody(required = false) FundDto.NoteAction request) {
        fundService.confirm(CurrentUser.require().id(), id,
                request == null ? null : request.note());
        return Map.of("ok", true);
    }

    @PostMapping("/funds/{id}/dispute")
    public Map<String, Object> disputeFund(@PathVariable("id") long id,
                                           @RequestBody(required = false) FundDto.NoteAction request) {
        fundService.dispute(CurrentUser.require().id(), id,
                request == null ? null : request.note());
        return Map.of("ok", true);
    }

    @PostMapping("/funds/{id}/resolve")
    public Map<String, Object> resolveFund(@PathVariable("id") long id,
                                           @RequestBody(required = false) FundDto.NoteAction request) {
        fundService.resolve(CurrentUser.require().id(), id,
                request == null ? null : request.note());
        return Map.of("ok", true);
    }

    // ---------- 请求体 ----------

    public record RejectRequest(@NotBlank String reason) {
    }

    public record ChangeRequest(
            @NotNull Long orderId,
            @NotBlank String changeType,
            Map<String, Object> proposal) {
    }

    public record ChangeRejectRequest(String reason) {
    }
}
