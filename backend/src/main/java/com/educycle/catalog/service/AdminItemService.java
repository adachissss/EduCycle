package com.educycle.catalog.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.catalog.domain.Availability;
import com.educycle.catalog.domain.Category;
import com.educycle.catalog.domain.Item;
import com.educycle.catalog.domain.ReviewStatus;
import com.educycle.catalog.dto.AdminItemDto;
import com.educycle.catalog.dto.ItemDto;
import com.educycle.catalog.repository.CategoryRepository;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.catalog.security.ItemImageFileRule;
import com.educycle.infrastructure.audit.AuditActions;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.infrastructure.common.NotificationEvent;
import com.educycle.infrastructure.common.UserNotifier;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.file.FileAttachmentRepository;
import com.educycle.infrastructure.web.PageResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 后台商品查询与审核（03 §2.2，REVIEWER 或 ADMIN）。 */
@Service
public class AdminItemService {

    private final ItemRepository itemRepository;
    private final CategoryRepository categoryRepository;
    private final AppUserRepository userRepository;
    private final FileAttachmentRepository attachmentRepository;
    private final UserNotifier notifier;
    private final AuditService auditService;

    public AdminItemService(ItemRepository itemRepository, CategoryRepository categoryRepository,
                            AppUserRepository userRepository, FileAttachmentRepository attachmentRepository,
                            UserNotifier notifier, AuditService auditService) {
        this.itemRepository = itemRepository;
        this.categoryRepository = categoryRepository;
        this.userRepository = userRepository;
        this.attachmentRepository = attachmentRepository;
        this.notifier = notifier;
        this.auditService = auditService;
    }

    /** 后台商品查询：含草稿与驳回；reviewStatus/availability 缺省不过滤。 */
    @Transactional(readOnly = true)
    public PageResponse<AdminItemDto.ListItem> list(String reviewStatus, String availability,
                                                    Long categoryId, String keyword, Pageable pageable) {
        parseEnum(reviewStatus, ReviewStatus.class, "reviewStatus");
        parseEnum(availability, Availability.class, "availability");
        Page<ItemRepository.AdminRow> rows = itemRepository.adminPage(
                blankToNull(reviewStatus), blankToNull(availability), categoryId, blankToNull(keyword), pageable);

        Map<Long, AdminItemDto.ListItem> byId = new LinkedHashMap<>();
        List<AdminItemDto.ListItem> items = new ArrayList<>();
        for (ItemRepository.AdminRow row : rows.getContent()) {
            AdminItemDto.ListItem item = byId.get(row.getId());
            if (item == null) {
                item = new AdminItemDto.ListItem(row.getId(), row.getTitle(), row.getCategoryId(),
                        row.getCategoryName(), row.getConditionGrade(),
                        Boolean.TRUE.equals(row.getForSale()), row.getSalePriceCents(),
                        Boolean.TRUE.equals(row.getForRent()), row.getDailyRentCents(),
                        row.getReviewStatus(), row.getReviewReason(), row.getAvailability(),
                        row.getCreatedAt(), row.getPublishedAt(), new ArrayList<>(),
                        new AdminItemDto.Owner(row.getOwnerId(), row.getOwnerUsername(),
                                row.getOwnerNickname(), row.getOwnerAvatarFileId()));
                byId.put(row.getId(), item);
                items.add(item);
            }
            if (row.getImageFileId() != null && item.images().size() < 3) {
                item.images().add(String.valueOf(row.getImageFileId()));
            }
        }
        return PageResponse.of(items, rows.getNumber(), rows.getSize(), rows.getTotalElements());
    }

    /** 后台详情：学生端字段 + 物主账号 + 审核信息 + 关联订单数（05 前恒 0）。 */
    @Transactional(readOnly = true)
    public AdminItemDto.Detail detail(long itemId) {
        Item item = itemRepository.findById(itemId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "商品不存在"));
        Category category = categoryRepository.findById(item.getCategoryId())
                .orElseThrow(() -> new BizException(ErrorCode.INTERNAL_ERROR, "品类缺失"));
        AppUser owner = userRepository.findById(item.getOwnerId())
                .orElseThrow(() -> new BizException(ErrorCode.INTERNAL_ERROR, "物主缺失"));
        List<String> images = attachmentRepository
                .findByBusinessTypeAndBusinessId(ItemImageFileRule.BUSINESS_TYPE, itemId).stream()
                .sorted(Comparator.comparing(com.educycle.infrastructure.file.FileAttachment::getSort)
                        .thenComparing(a -> a.getFile().getId()))
                .map(a -> String.valueOf(a.getFile().getId()))
                .toList();
        return new AdminItemDto.Detail(item.getId(), item.getTitle(), item.getDescription(),
                item.getConditionGrade().name(), item.getFlaws(), item.getAccessories(), images,
                item.getCategoryId(), category.getName(), item.getAttrs(),
                item.getForSale(), item.getSalePriceCents(), item.getForRent(), item.getDailyRentCents(),
                item.getDepositCents(), item.getMinRentDays(), item.getMaxRentDays(),
                item.getServiceFeeCents(), item.getServiceFeeNote(), item.getAvailability().name(),
                item.getPublishedAt(), owner.getUsername(),
                ItemDto.Owner.of(owner.getId(), owner.getNickname(), owner.getAvatarFileId()),
                item.getReviewStatus().name(), item.getReviewReason(), item.getReviewedBy(),
                item.getReviewedAt(), 0L);
    }

    /** 审核通过（03 §2.2）：首次通过写 published_at；通知物主；记审计。 */
    @Transactional
    public void approve(long itemId, long adminId) {
        Item item = get(itemId);
        if (item.getReviewStatus() != ReviewStatus.PENDING) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "该商品不在待审状态");
        }
        Instant now = Instant.now();
        item.setReviewStatus(ReviewStatus.APPROVED);
        item.setReviewedBy(adminId);
        item.setReviewedAt(now);
        item.setReviewReason(null);
        if (item.getPublishedAt() == null) {
            item.setPublishedAt(now);
        }
        itemRepository.save(item);
        notifier.notify(new NotificationEvent(item.getOwnerId(), "ITEM_APPROVED",
                "ITEM_APPROVED:" + itemId + ":" + now,
                "商品审核已通过", "你的商品「" + item.getTitle() + "」已通过审核，开始展示。",
                "ITEM", itemId));
        auditService.record(adminId, AuditActions.ITEM_APPROVE, "item", itemId);
    }

    /** 审核驳回（03 §2.2）：reason 必填；驳回即下架；通知物主；记审计。 */
    @Transactional
    public void reject(long itemId, String reason, long adminId) {
        if (reason == null || reason.isBlank()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "驳回原因必填");
        }
        Item item = get(itemId);
        if (item.getReviewStatus() != ReviewStatus.PENDING) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "该商品不在待审状态");
        }
        Instant now = Instant.now();
        item.setReviewStatus(ReviewStatus.REJECTED);
        item.setReviewReason(reason.trim());
        item.setReviewedBy(adminId);
        item.setReviewedAt(now);
        if (item.getAvailability() == Availability.AVAILABLE) {
            item.setAvailability(Availability.OFF_SHELF);
        }
        itemRepository.save(item);
        notifier.notify(new NotificationEvent(item.getOwnerId(), "ITEM_REJECTED",
                "ITEM_REJECTED:" + itemId + ":" + now,
                "商品审核未通过", "你的商品「" + item.getTitle() + "」被驳回，原因：" + reason.trim(),
                "ITEM", itemId));
        auditService.record(adminId, AuditActions.ITEM_REJECT, "item", itemId, reason.trim(), null);
    }

    /** 违规下架（03 §2.2）：仅 AVAILABLE 可下架；占用中/租出中走案件处理；记审计。 */
    @Transactional
    public void takedown(long itemId, String reason, long adminId) {
        if (reason == null || reason.isBlank()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "下架原因必填");
        }
        Item item = get(itemId);
        if (item.getAvailability() == Availability.OCCUPIED || item.getAvailability() == Availability.RENTING_OUT) {
            throw new BizException(ErrorCode.CONFLICT, "商品处于交易中，请走案件处理");
        }
        if (item.getAvailability() != Availability.AVAILABLE) {
            throw new BizException(ErrorCode.CONFLICT, "商品当前不可下架");
        }
        item.setAvailability(Availability.OFF_SHELF);
        itemRepository.save(item);
        auditService.record(adminId, AuditActions.ITEM_TAKE_DOWN, "item", itemId, reason.trim(), null);
    }

    private Item get(long itemId) {
        return itemRepository.findById(itemId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "商品不存在"));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static <E extends Enum<E>> void parseEnum(String value, Class<E> type, String field) {
        if (value == null || value.isBlank()) {
            return;
        }
        try {
            Enum.valueOf(type, value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 取值无效");
        }
    }
}
