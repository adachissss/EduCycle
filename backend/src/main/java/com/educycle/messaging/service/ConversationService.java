package com.educycle.messaging.service;

import com.educycle.infrastructure.web.PageResponse;
import com.educycle.messaging.dto.ConversationDto;
import com.educycle.messaging.dto.MessageDto;
import org.springframework.data.domain.Pageable;

import java.util.Optional;

/** 会话、消息与未读状态的学生端和管理端用例。 */
public interface ConversationService {

    /** 发送结果：created 区分新建（201）与幂等重放（200）。 */
    record SendResult(MessageDto.Message message, boolean created) {}

    /** 会话列表：按最近一条消息时间倒序，含未读数。 */
    PageResponse<ConversationDto.ListItem> list(long me, Pageable pageable);

    /** 全局聊天未读（与列表 unreadCount 同口径；全局数不用分页求和）。 */
    ConversationDto.UnreadCountResponse unreadCount(long me);

    /** 单会话详情（05 §3.2 头部：对方 + 关联对象）：参与者视图。 */
    ConversationDto.ListItem detail(long me, long conversationId);

    /** 订单会话 ID（订单详情“协商记录”入口）；未创建返回 empty。 */
    Optional<Long> findOrderConversationId(long orderId);

    /**
     * 获取或创建会话（04 §2.1）：幂等。
     * ITEM：商品须 APPROVED 且非 SOLD；ORDER：须为订单参与者（OrderViewPort，05 实现）。
     */
    ConversationDto.ListItem getOrCreate(long me, ConversationDto.CreateRequest req);

    /** 消息查询（04 §2.1）：beforeId 翻历史（倒序页）/ afterId 拉新（正序）/ 缺省最新 limit 条。 */
    MessageDto.MessagePage messages(long me, long conversationId, Long beforeId, Long afterId, int limit);

    /**
     * 发送消息按用户限流，clientMsgId 幂等
     * （重发返回原消息 200，同 key 不同内容 DUPLICATE_CLIENT_KEY）；图片同事务绑定。
     */
    SendResult send(long me, long conversationId, MessageDto.SendRequest req);

    /** 已读（04 §2.1）：更新 conversation_read 游标（只进不退）。 */
    void markRead(long me, long conversationId, long messageId);

    /** 业务系统消息（如“求租已成交，订单自动取消”）：由系统通知账号写入，不参与用户会话权限校验。 */
    void sendSystemMessage(long conversationId, String text);

    /** 会话排查列表：kind/participantId 可选过滤。 */
    PageResponse<ConversationDto.AdminListItem> adminList(String kind, Long participantId, Pageable pageable);

    /** 单会话排查详情（05 §3.5）：形状同后台列表项，供详情页刷新后自足。 */
    ConversationDto.AdminListItem adminDetail(long conversationId);

    /** 消息原文（含 HIDDEN）。 */
    MessageDto.MessagePage adminMessages(long conversationId, Long beforeId, int limit);

    /** 隐藏消息（04 §2.2）：学生端不可见原文；记审计。 */
    void hideMessage(long messageId, String reason, long adminId);

    /** 恢复显示（04 §2.2）：记审计。 */
    void showMessage(long messageId, long adminId);
}
