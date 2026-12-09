package com.educycle.messaging.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.infrastructure.persistence.CrudMapper;
import com.educycle.messaging.domain.ChatMessage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;

@Mapper
public interface ChatMessageRepository extends CrudMapper<ChatMessage> {

    /** 消息幂等键只在同一会话内唯一。 */
    default Optional<ChatMessage> findByConversationIdAndClientMsgId(Long conversationId, String clientMsgId) {
        return Optional.ofNullable(selectOne(Wrappers.<ChatMessage>lambdaQuery()
                .eq(ChatMessage::getConversationId, conversationId).eq(ChatMessage::getClientMsgId, clientMsgId)));
    }

    default Optional<ChatMessage> findByTradeEventId(Long tradeEventId) {
        return Optional.ofNullable(selectOne(Wrappers.<ChatMessage>lambdaQuery()
                .eq(ChatMessage::getTradeEventId, tradeEventId)));
    }

    /** 图片消息读权限校验仍要读取消息状态。 */
    default Optional<ChatMessage> findByFileId(Long fileId) {
        return Optional.ofNullable(selectOne(Wrappers.<ChatMessage>lambdaQuery().eq(ChatMessage::getFileId, fileId)));
    }

    default void updateStatus(long id, ChatMessage.Status status) {
        update(Wrappers.<ChatMessage>lambdaUpdate().eq(ChatMessage::getId, id).set(ChatMessage::getStatus, status));
    }

    List<ChatMessage> findOlder(@Param("cid") long conversationId, @Param("beforeId") long beforeId,
                                @Param("page") Pageable pageable);

    List<ChatMessage> findNewer(@Param("cid") long conversationId, @Param("afterId") long afterId,
                                @Param("page") Pageable pageable);

    List<ChatMessage> findLatest(@Param("cid") long conversationId, @Param("page") Pageable pageable);

    boolean existsOlderThan(@Param("cid") long conversationId, @Param("id") long id);
}
