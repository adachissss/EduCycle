package com.educycle.messaging.repository;

import com.educycle.messaging.domain.Conversation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ConversationRepository extends JpaRepository<Conversation, Long> {

    /** ITEM 会话：同一商品同一两人唯一（04 §1）。 */
    Optional<Conversation> findByKindAndItemIdAndParticipant1IdAndParticipant2Id(
            Conversation.Kind kind, Long itemId, Long participant1Id, Long participant2Id);

    /** ORDER 会话：按订单唯一（04 §1）。 */
    Optional<Conversation> findByKindAndOrderId(Conversation.Kind kind, Long orderId);

    /** DEMAND 会话：同一需求同一两人唯一（求租沟通，无商品）。 */
    Optional<Conversation> findByKindAndSourceDemandIdAndParticipant1IdAndParticipant2Id(
            Conversation.Kind kind, Long sourceDemandId, Long participant1Id, Long participant2Id);

    /** 某商品下我参与的全部 ITEM 会话（物主打开咨询幂等用）。 */
    @Query("select c from Conversation c where c.kind = :kind and c.itemId = :itemId " +
            "and (c.participant1Id = :me or c.participant2Id = :me)")
    List<Conversation> findItemConversations(@Param("kind") Conversation.Kind kind,
                                             @Param("itemId") long itemId, @Param("me") long me);

    /** 会话行（学生端列表）：最近一条消息 + 未读数，按最近消息时间倒序（04 §2.1）。 */
    @Query(value =
            "select c.id as id, c.kind as kind, c.status as status, " +
            "c.participant1_id as participant1Id, c.participant2_id as participant2Id, " +
            "c.item_id as itemId, c.order_id as orderId, c.source_demand_id as sourceDemandId, c.created_at as createdAt, " +
            "m.id as lastMessageId, m.content_type as lastMessageType, m.text as lastMessageText, " +
            "m.file_id as lastMessageFileId, m.status as lastMessageStatus, m.created_at as lastMessageAt, " +
            "(select count(*) from chat_message cm " +
            "  where cm.conversation_id = c.id and cm.sender_id <> :me and cm.status = 'VISIBLE' " +
            "  and cm.id > coalesce(cr.last_read_message_id, 0)) as unreadCount " +
            "from conversation c " +
            "left join chat_message m on m.id = (select max(cm2.id) from chat_message cm2 where cm2.conversation_id = c.id) " +
            "left join conversation_read cr on cr.conversation_id = c.id and cr.user_id = :me " +
            "where c.participant1_id = :me or c.participant2_id = :me " +
            "order by coalesce(m.created_at, c.created_at) desc, c.id desc",
            countQuery =
            "select count(*) from conversation c where c.participant1_id = :me or c.participant2_id = :me",
            nativeQuery = true)
    Page<ConversationRow> participantPage(@Param("me") long me, Pageable pageable);

    /** 后台排查列表（04 §2.2）：kind/participantId 可选过滤。 */
    @Query(value =
            "select c.id as id, c.kind as kind, c.status as status, " +
            "c.participant1_id as participant1Id, c.participant2_id as participant2Id, " +
            "c.item_id as itemId, c.order_id as orderId, c.source_demand_id as sourceDemandId, c.created_at as createdAt, " +
            "m.id as lastMessageId, m.content_type as lastMessageType, m.text as lastMessageText, " +
            "m.file_id as lastMessageFileId, m.status as lastMessageStatus, m.created_at as lastMessageAt " +
            "from conversation c " +
            "left join chat_message m on m.id = (select max(cm2.id) from chat_message cm2 where cm2.conversation_id = c.id) " +
            "where (cast(:kind as varchar) is null or c.kind = :kind) " +
            "and (cast(:participantId as bigint) is null or c.participant1_id = :participantId or c.participant2_id = :participantId) " +
            "order by coalesce(m.created_at, c.created_at) desc, c.id desc",
            countQuery =
            "select count(*) from conversation c " +
            "where (cast(:kind as varchar) is null or c.kind = :kind) " +
            "and (cast(:participantId as bigint) is null or c.participant1_id = :participantId or c.participant2_id = :participantId)",
            nativeQuery = true)
    Page<ConversationRow> adminPage(@Param("kind") String kind,
                                    @Param("participantId") Long participantId,
                                    Pageable pageable);

    /** 用户是否为会话参与者（FileAccessRule 判定用）。 */
    @Query("select count(c) > 0 from Conversation c where c.id = :cid " +
            "and (c.participant1Id = :uid or c.participant2Id = :uid)")
    boolean isParticipant(@Param("cid") long conversationId, @Param("uid") long userId);

    /** 单会话行（getOrCreate 响应用），形状同 participantPage。 */
    @Query(value =
            "select c.id as id, c.kind as kind, c.status as status, " +
            "c.participant1_id as participant1Id, c.participant2_id as participant2Id, " +
            "c.item_id as itemId, c.order_id as orderId, c.source_demand_id as sourceDemandId, c.created_at as createdAt, " +
            "m.id as lastMessageId, m.content_type as lastMessageType, m.text as lastMessageText, " +
            "m.file_id as lastMessageFileId, m.status as lastMessageStatus, m.created_at as lastMessageAt, " +
            "(select count(*) from chat_message cm " +
            "  where cm.conversation_id = c.id and cm.sender_id <> :me and cm.status = 'VISIBLE' " +
            "  and cm.id > coalesce(cr.last_read_message_id, 0)) as unreadCount " +
            "from conversation c " +
            "left join chat_message m on m.id = (select max(cm2.id) from chat_message cm2 where cm2.conversation_id = c.id) " +
            "left join conversation_read cr on cr.conversation_id = c.id and cr.user_id = :me " +
            "where c.id = :cid",
            nativeQuery = true)
    List<ConversationRow> findRowsById(@Param("cid") long conversationId, @Param("me") long me);

    /** 全局聊天未读（与列表 unreadCount 同口径：对方发送 + 可见 + ID 大于本人游标）。 */
    @Query(value =
            "select (select count(*) from conversation c " +
            "          left join conversation_read cr on cr.conversation_id = c.id and cr.user_id = :me " +
            "          where (c.participant1_id = :me or c.participant2_id = :me) " +
            "          and exists (select 1 from chat_message cm " +
            "                       where cm.conversation_id = c.id and cm.sender_id <> :me and cm.status = 'VISIBLE' " +
            "                       and cm.id > coalesce(cr.last_read_message_id, 0))) as conversationCount, " +
            "(select count(*) from conversation c " +
            "   left join conversation_read cr on cr.conversation_id = c.id and cr.user_id = :me " +
            "   join chat_message cm on cm.conversation_id = c.id " +
            "   where (c.participant1_id = :me or c.participant2_id = :me) " +
            "   and cm.sender_id <> :me and cm.status = 'VISIBLE' " +
            "   and cm.id > coalesce(cr.last_read_message_id, 0)) as count",
            nativeQuery = true)
    UnreadCountSummary unreadCountSummary(@Param("me") long me);

    /** 全局未读计数：{未读消息数 count, 未读会话数 conversationCount}。 */
    interface UnreadCountSummary {
        Long getCount();

        Long getConversationCount();
    }

    /** 会话列表行（Java 侧补充 partner/item/order 信息）。 */
    interface ConversationRow {
        Long getId();

        String getKind();

        String getStatus();

        Long getParticipant1Id();

        Long getParticipant2Id();

        Long getItemId();

        Long getOrderId();

        Long getSourceDemandId();

        Instant getCreatedAt();

        Long getLastMessageId();

        String getLastMessageType();

        String getLastMessageText();

        Long getLastMessageFileId();

        String getLastMessageStatus();

        Instant getLastMessageAt();

        Long getUnreadCount();
    }
}
