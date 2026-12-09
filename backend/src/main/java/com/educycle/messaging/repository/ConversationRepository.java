package com.educycle.messaging.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.infrastructure.persistence.CrudMapper;
import com.educycle.messaging.domain.Conversation;
import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Mapper
public interface ConversationRepository extends CrudMapper<Conversation> {

    default Optional<Conversation> findByKindAndItemIdAndParticipant1IdAndParticipant2Id(
            Conversation.Kind kind, Long itemId, Long participant1Id, Long participant2Id) {
        return Optional.ofNullable(selectOne(Wrappers.<Conversation>lambdaQuery().eq(Conversation::getKind, kind)
                .eq(Conversation::getItemId, itemId).eq(Conversation::getParticipant1Id, participant1Id)
                .eq(Conversation::getParticipant2Id, participant2Id)));
    }

    default Optional<Conversation> findByKindAndOrderId(Conversation.Kind kind, Long orderId) {
        return Optional.ofNullable(selectOne(Wrappers.<Conversation>lambdaQuery()
                .eq(Conversation::getKind, kind).eq(Conversation::getOrderId, orderId)));
    }

    default Optional<Conversation> findByKindAndSourceDemandIdAndParticipant1IdAndParticipant2Id(
            Conversation.Kind kind, Long sourceDemandId, Long participant1Id, Long participant2Id) {
        return Optional.ofNullable(selectOne(Wrappers.<Conversation>lambdaQuery().eq(Conversation::getKind, kind)
                .eq(Conversation::getSourceDemandId, sourceDemandId).eq(Conversation::getParticipant1Id, participant1Id)
                .eq(Conversation::getParticipant2Id, participant2Id)));
    }

    default List<Conversation> findItemConversations(Conversation.Kind kind, long itemId, long me) {
        return selectList(Wrappers.<Conversation>lambdaQuery()
                .eq(Conversation::getKind, kind).eq(Conversation::getItemId, itemId)
                .and(w -> w.eq(Conversation::getParticipant1Id, me).or().eq(Conversation::getParticipant2Id, me)));
    }

    default void updateItemId(long conversationId, long itemId) {
        update(Wrappers.<Conversation>lambdaUpdate()
                .eq(Conversation::getId, conversationId).set(Conversation::getItemId, itemId));
    }

    /** 商品会话只认第一个来源需求，并发设置也不覆盖。 */
    default void bindSourceDemandIfEmpty(long conversationId, long sourceDemandId) {
        update(Wrappers.<Conversation>lambdaUpdate().eq(Conversation::getId, conversationId)
                .isNull(Conversation::getSourceDemandId).set(Conversation::getSourceDemandId, sourceDemandId));
    }

    default Page<ConversationRow> participantPage(long me, Pageable page) {
        return new PageImpl<>(listParticipantRows(me, page), page, countParticipantRows(me));
    }

    List<ConversationRow> listParticipantRows(@Param("me") long me, @Param("page") Pageable page);

    long countParticipantRows(@Param("me") long me);

    default Page<ConversationRow> adminPage(String kind, Long participantId, Pageable page) {
        return new PageImpl<>(listAdminRows(kind, participantId, page), page, countAdminRows(kind, participantId));
    }

    List<ConversationRow> listAdminRows(@Param("kind") String kind, @Param("participantId") Long participantId,
                                        @Param("page") Pageable page);

    long countAdminRows(@Param("kind") String kind, @Param("participantId") Long participantId);

    boolean isParticipant(@Param("cid") long conversationId, @Param("uid") long userId);

    List<ConversationRow> findRowsById(@Param("cid") long conversationId, @Param("me") long me);

    UnreadCountSummary unreadCountSummary(@Param("me") long me);

    @Getter @Setter
    class UnreadCountSummary {
        private Long count;
        private Long conversationCount;
    }

    /** 列表投影，不去关联表反序列化完整领域实体。 */
    @Getter @Setter
    class ConversationRow {
        private Long id;
        private String kind;
        private String status;
        private Long participant1Id;
        private Long participant2Id;
        private Long itemId;
        private Long orderId;
        private Long sourceDemandId;
        private LocalDateTime createdAt;
        private Long lastMessageId;
        private String lastMessageType;
        private String lastMessageText;
        private Long lastMessageFileId;
        private String lastMessageStatus;
        private LocalDateTime lastMessageAt;
        private Long unreadCount;
    }
}
