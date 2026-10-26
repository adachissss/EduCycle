package com.educycle.messaging.controller;

import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.messaging.dto.ConversationDto;
import com.educycle.messaging.dto.MessageDto;
import com.educycle.messaging.service.ConversationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;

import com.educycle.infrastructure.web.PageResponse;

/** 会话与聊天消息（04 §2.1）。 */
@RestController
@Validated
@RequestMapping("/api/v1/conversations")
public class ConversationController {

    private final ConversationService conversationService;

    public ConversationController(ConversationService conversationService) {
        this.conversationService = conversationService;
    }

    /** 会话列表（按最近消息时间倒序，含未读数）。 */
    @GetMapping
    public PageResponse<ConversationDto.ListItem> list(@Valid PageQuery page) {
        return conversationService.list(CurrentUser.require().id(), page.toPageable());
    }

    /** 获取或创建会话（幂等；ITEM 按“商品 + 两人”去重，ORDER 按订单）。 */
    @PostMapping
    public ConversationDto.ListItem getOrCreate(@Valid @RequestBody ConversationDto.CreateRequest request) {
        return conversationService.getOrCreate(CurrentUser.require().id(), request);
    }

    /** 全局聊天未读 {count, conversationCount}（导航角标用；不用分页求和）。 */
    @GetMapping("/unread-count")
    public ConversationDto.UnreadCountResponse unreadCount() {
        return conversationService.unreadCount(CurrentUser.require().id());
    }

    /** 单会话详情（对方、关联对象、未读数；刷新后自足）。 */
    @GetMapping("/{id}")
    public ConversationDto.ListItem detail(@PathVariable("id") long id) {
        return conversationService.detail(CurrentUser.require().id(), id);
    }

    /** 消息查询：beforeId 翻历史 / afterId 拉新（缺省返回最新 limit 条）。 */
    @GetMapping("/{id}/messages")
    public MessageDto.MessagePage messages(
            @PathVariable("id") long id,
            @RequestParam(value = "beforeId", required = false) Long beforeId,
            @RequestParam(value = "afterId", required = false) Long afterId,
            @RequestParam(value = "limit", defaultValue = "20") @Min(1) @Max(50) int limit) {
        return conversationService.messages(CurrentUser.require().id(), id, beforeId, afterId, limit);
    }

    /** 发送消息（201；clientMsgId 幂等重发返回 200 原消息）。 */
    @PostMapping("/{id}/messages")
    public ResponseEntity<MessageDto.Message> send(@PathVariable("id") long id,
                                                   @Valid @RequestBody MessageDto.SendRequest request) {
        ConversationService.SendResult result = conversationService.send(CurrentUser.require().id(), id, request);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result.message());
    }

    /** 已读（204）：更新 conversation_read 游标。 */
    @PostMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(@PathVariable("id") long id,
                     @Valid @RequestBody MessageDto.ReadRequest request) {
        conversationService.markRead(CurrentUser.require().id(), id, request.messageId());
    }
}
