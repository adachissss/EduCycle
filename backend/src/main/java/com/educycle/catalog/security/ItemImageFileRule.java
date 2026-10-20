package com.educycle.catalog.security;

import com.educycle.catalog.domain.Item;
import com.educycle.catalog.domain.ReviewStatus;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.infrastructure.file.FileAccessRule;
import com.educycle.infrastructure.file.FileAttachmentRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * 商品图片读权限（03 §1）：商品物主可读自己商品的全部图片；
 * APPROVED 商品图片对登录学生可读（列表/详情公开展示）；后台账号可读全部（FileService 前置判定）。
 */
@Component
public class ItemImageFileRule implements FileAccessRule {

    public static final String BUSINESS_TYPE = "item_image";

    private final FileAttachmentRepository attachmentRepository;
    private final ItemRepository itemRepository;

    public ItemImageFileRule(FileAttachmentRepository attachmentRepository, ItemRepository itemRepository) {
        this.attachmentRepository = attachmentRepository;
        this.itemRepository = itemRepository;
    }

    @Override
    public String businessType() {
        return BUSINESS_TYPE;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean canRead(long fileId, long userId) {
        return attachmentRepository.findBusinessIdsByFileIdAndBusinessType(fileId, BUSINESS_TYPE).stream()
                .map(itemRepository::findById)
                .filter(Optional::isPresent)
                .map(Optional::get)
                .anyMatch(item -> canReadItem(item, userId));
    }

    private static boolean canReadItem(Item item, long userId) {
        return item.getReviewStatus() == ReviewStatus.APPROVED || item.getOwnerId().equals(userId);
    }
}
