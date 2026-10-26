package com.educycle.trade.controller;

import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.trade.dto.HandoverDto;
import com.educycle.trade.dto.OrderDto;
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

/** 交易记录接口（05 §3）：列表、详情、确认/拒绝/撤回、变更、交接。交易创建走会话约定接口。 */
@Validated
@RestController
@RequestMapping("/api/v1")
public class OrderController {

    private final TradeOrderService orderService;
    private final OrderChangeService changeService;
    private final HandoverService handoverService;

    public OrderController(TradeOrderService orderService,
                           OrderChangeService changeService,
                           HandoverService handoverService) {
        this.orderService = orderService;
        this.changeService = changeService;
        this.handoverService = handoverService;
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
    public Map<String, Object> accept(@PathVariable("id") long id,
                                      @Valid @RequestBody AcceptRequest request) {
        orderService.accept(CurrentUser.require().id(), id, request.revision());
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

    // ---------- 请求体 ----------

    public record AcceptRequest(
            @NotNull Integer revision) {
    }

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
