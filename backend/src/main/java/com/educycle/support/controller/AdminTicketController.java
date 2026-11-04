package com.educycle.support.controller;

import com.educycle.support.domain.*;
import com.educycle.support.dto.TicketDto.*;
import com.educycle.support.service.TicketService;
import com.educycle.infrastructure.web.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController @Validated @RequiredArgsConstructor @RequestMapping("/api/v1/admin/tickets")
public class AdminTicketController {
    private final TicketService service;
    @GetMapping
    public PageResponse<TicketView> list(@RequestParam(required = false) TicketStatus status,
            @RequestParam(required = false) TicketCategory category,
            @RequestParam(required = false) @Size(max = 80) String keyword, @Valid PageQuery query) {
        return service.list(CurrentUser.require(), true, status, category, keyword, query);
    }
    @GetMapping("/{id}")
    public TicketView detail(@PathVariable long id) { return service.detail(CurrentUser.require(), id, true); }
    @GetMapping("/{id}/messages")
    public PageResponse<MessageView> messages(@PathVariable long id, @Valid PageQuery query) {
        return service.messages(CurrentUser.require(), id, true, query);
    }
    @PostMapping("/{id}/replies")
    public TicketView reply(@PathVariable long id, @Valid @RequestBody ReplyRequest request) {
        return service.reply(CurrentUser.require(), id, true, request);
    }
}
