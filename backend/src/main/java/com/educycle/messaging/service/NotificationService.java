package com.educycle.messaging.service;

import com.educycle.infrastructure.web.PageResponse;
import com.educycle.messaging.dto.NotificationDto;
import org.springframework.data.domain.Pageable;

/** 通知列表与已读状态。 */
public interface NotificationService {

    PageResponse<NotificationDto.Item> list(long userId, boolean unreadOnly, Pageable pageable);

    /** 标记已读（204）：仅本人通知，他人/不存在 404。 */
    void markRead(long userId, long notificationId);

    /** 全部已读（204）。 */
    void markAllRead(long userId);

    long unreadCount(long userId);
}
