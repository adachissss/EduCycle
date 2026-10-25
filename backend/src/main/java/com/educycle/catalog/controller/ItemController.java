package com.educycle.catalog.controller;

import com.educycle.catalog.dto.ItemDto;
import com.educycle.catalog.dto.ItemRequests;
import com.educycle.catalog.service.ItemService;
import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 学生端商品（03 §2.1）。 */
@RestController
@RequestMapping("/api/v1/items")
public class ItemController {

    private final ItemService service;

    public ItemController(ItemService service) {
        this.service = service;
    }

    /** 商品列表：keyword/categoryId/mode/priceMin/priceMax/availability 可选；availability 缺省 AVAILABLE，支持 occupied/renting_out/all。 */
    @GetMapping
    public PageResponse<ItemDto.ListItem> list(@RequestParam(required = false) String keyword,
                                               @RequestParam(required = false) Long categoryId,
                                               @RequestParam(required = false) String mode,
                                               @RequestParam(required = false) Long priceMin,
                                               @RequestParam(required = false) Long priceMax,
                                               @RequestParam(required = false) String availability,
                                               @Valid PageQuery page) {
        CurrentUser.require();
        return service.search(keyword, categoryId, mode, priceMin, priceMax, availability, page.toPageable());
    }

    /** 我的商品：status 缺省 all。 */
    @GetMapping("/mine")
    public PageResponse<ItemDto.MineItem> mine(@RequestParam(required = false) String status,
                                               @Valid PageQuery page) {
        return service.mine(CurrentUser.require().id(), status, page.toPageable());
    }

    /** 发布商品：submit=true → PENDING；false → DRAFT。 */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ItemDto.PublishResult publish(@Valid @RequestBody ItemRequests.PublishRequest request) {
        return service.publish(CurrentUser.require().id(), request);
    }

    /** 商品详情：他人仅见 APPROVED（否则 404）。 */
    @GetMapping("/{id}")
    public ItemDto.Detail detail(@PathVariable("id") Long id) {
        CurrentUser user = CurrentUser.require();
        return service.detail(user.id(), id, user.isBackend());
    }

    /** 编辑（物主）：OCCUPIED/RENTING_OUT/SOLD 不可编辑；内容变更回 PENDING。 */
    @PatchMapping("/{id}")
    public ItemDto.EditResult edit(@PathVariable("id") Long id,
                                   @Valid @RequestBody ItemRequests.EditRequest request) {
        return service.edit(CurrentUser.require().id(), id, request);
    }

    /** 提交审核（物主）：仅 DRAFT → PENDING。 */
    @PostMapping("/{id}/publish")
    public ItemDto.PublishResult publish(@PathVariable("id") Long id) {
        return service.publishDraft(CurrentUser.require().id(), id);
    }

    /** 上下架（物主）：下架仅 AVAILABLE；上架需 APPROVED 且 OFF_SHELF。 */
    @PostMapping("/{id}/shelf")
    public ItemDto.ShelfResult shelf(@PathVariable("id") Long id,
                                     @Valid @RequestBody ItemRequests.ShelfRequest request) {
        return service.shelf(CurrentUser.require().id(), id, request.on());
    }
}
