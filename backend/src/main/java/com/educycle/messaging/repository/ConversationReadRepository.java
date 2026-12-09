package com.educycle.messaging.repository;

import com.educycle.messaging.domain.ConversationRead;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Optional;

/** 复合主键 (conversation_id, user_id)，不使用单列主键的通用 CRUD。 */
@Mapper
public interface ConversationReadRepository {
    Optional<ConversationRead> findForUser(@Param("cid") long conversationId, @Param("uid") long userId);

    /** 游标只进不退，单条 SQL 同时处理新游标及并发上报。 */
    int advanceCursor(@Param("cid") long conversationId, @Param("uid") long userId, @Param("msg") long messageId);
}
