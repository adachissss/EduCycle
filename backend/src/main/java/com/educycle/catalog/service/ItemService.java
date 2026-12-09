package com.educycle.catalog.service;

import com.educycle.catalog.dto.ItemDto;
import com.educycle.catalog.dto.ItemRequests;
import com.educycle.infrastructure.web.PageResponse;
import org.springframework.data.domain.Pageable;

/** 商品：发布/编辑/列表/详情/上下架（03 §2.1）。实物占用流转由 trade（05）负责。 */
public interface ItemService {

    /** 商品列表（03 §2.1）：APPROVED 且 AVAILABLE/OCCUPIED/RENTING_OUT，单条 SQL 聚合。 */
    PageResponse<ItemDto.ListItem> search(String keyword, Long categoryId, String mode,
                                          Long priceMin, Long priceMax, String availability,
                                          Pageable pageable);

    /** 公开主页：某物主审核通过且当前可租/可售的商品（仅公开字段）。 */
    PageResponse<ItemDto.ListItem> publicByOwner(long ownerId, Pageable pageable);

    /** 我的商品（03 §2.1）：status 缺省 all；review 状态与 availability 取值二选一过滤。 */
    PageResponse<ItemDto.MineItem> mine(long userId, String status, Pageable pageable);

    /** 商品详情（03 §2.1）：他人仅见 APPROVED（否则 404）；物主/后台视角额外返回审核信息。 */
    ItemDto.Detail detail(long userId, long itemId, boolean backend);

    /** 发布（03 §2.1）：submit=true → PENDING 并通知后台；false → DRAFT。文件绑定同事务。 */
    ItemDto.PublishResult publish(long userId, ItemRequests.PublishRequest req);

    /**
     * 编辑（03 §2.1）：OCCUPIED/RENTING_OUT/SOLD 不可编辑（CONFLICT）；
     * 内容类字段变更回 PENDING 重审（重审期间保持可交易），价格类字段不触发重审。
     */
    ItemDto.EditResult edit(long userId, long itemId, ItemRequests.EditRequest req);

    /** 提交审核（03 §2.1）：仅 DRAFT → PENDING。 */
    ItemDto.PublishResult publishDraft(long userId, long itemId);

    /** 上下架（03 §2.1）：下架仅 AVAILABLE；上架需 APPROVED 且 OFF_SHELF。下架不取消已有订单。 */
    ItemDto.ShelfResult shelf(long userId, long itemId, boolean on);
}
