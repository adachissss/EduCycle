package com.educycle.messaging.controller;

import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.messaging.dto.NotificationDto;
import com.educycle.messaging.service.NotificationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 站内通知（04 §2.1，仅本人通知）。 */
@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    /** 通知列表（倒序；unreadOnly 仅未读）。 */
    @GetMapping
    public PageResponse<NotificationDto.Item> list(@Valid PageQuery page,
                                                   @RequestParam(value = "unreadOnly", required = false)
                                                   Boolean unreadOnly) {
        return notificationService.list(CurrentUser.require().id(),
                Boolean.TRUE.equals(unreadOnly), page.toPageable());
    }

    /** 标记已读（204）。 */
    @PostMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(@PathVariable("id") long id) {
        notificationService.markRead(CurrentUser.require().id(), id);
    }

    /** 全部已读（204）。 */
    @PostMapping("/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markAllRead() {
        notificationService.markAllRead(CurrentUser.require().id());
    }

    /** 未读数。 */
    @GetMapping("/unread-count")
    public NotificationDto.UnreadCountResponse unreadCount() {
        return new NotificationDto.UnreadCountResponse(notificationService.unreadCount(CurrentUser.require().id()));
    }
}
