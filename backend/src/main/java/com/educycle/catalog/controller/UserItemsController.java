package com.educycle.catalog.controller;

import com.educycle.catalog.dto.ItemDto;
import com.educycle.catalog.service.ItemService;
import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 公开用户主页：该用户的在售/在租商品（仅 APPROVED + AVAILABLE）。 */
@RestController
@RequestMapping("/api/v1/users")
public class UserItemsController {

    private final ItemService service;

    public UserItemsController(ItemService service) {
        this.service = service;
    }

    @GetMapping("/{id}/items")
    public PageResponse<ItemDto.ListItem> items(@PathVariable("id") long id, @Valid PageQuery page) {
        CurrentUser.require();
        return service.publicByOwner(id, page.toPageable());
    }
}
