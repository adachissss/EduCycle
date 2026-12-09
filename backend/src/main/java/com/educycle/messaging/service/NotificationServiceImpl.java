package com.educycle.messaging.service;

import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.messaging.domain.Notification;
import com.educycle.messaging.dto.NotificationDto;
import com.educycle.messaging.repository.NotificationRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/** 通知查询与已读（04 §2.1，仅本人通知）。 */
@Service("notificationService")
public class NotificationServiceImpl implements NotificationService {

    private final NotificationRepository repository;

    public NotificationServiceImpl(NotificationRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<NotificationDto.Item> list(long userId, boolean unreadOnly, Pageable pageable) {
        Page<Notification> page = repository.listPage(userId, unreadOnly, pageable);
        return PageResponse.of(page.getContent().stream()
                        .map(n -> new NotificationDto.Item(n.getId(), n.getEventType(), n.getRefType(),
                                n.getRefId(), n.getTitle(), n.getBody(), n.getReadAt(), n.getCreatedAt()))
                        .toList(),
                page.getNumber(), page.getSize(), page.getTotalElements());
    }

    /** 标记已读（204）：仅本人通知，他人/不存在 404。 */
    @Override
    @Transactional
    public void markRead(long userId, long notificationId) {
        Notification n = repository.findByIdAndUserId(notificationId, userId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "通知不存在"));
        if (n.getReadAt() == null) {
            n.setReadAt(Instant.now());
            repository.save(n);
        }
    }

    /** 全部已读（204）。 */
    @Override
    @Transactional
    public void markAllRead(long userId) {
        repository.markAllRead(userId, Instant.now());
    }

    @Override
    @Transactional(readOnly = true)
    public long unreadCount(long userId) {
        return repository.countByUserIdAndReadAtIsNull(userId);
    }
}
