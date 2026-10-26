package com.educycle.messaging.repository;

import com.educycle.messaging.domain.ConversationRead;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ConversationReadRepository extends JpaRepository<ConversationRead, ConversationRead.Key> {

    @Query("select r from ConversationRead r where r.id.conversationId = :cid and r.id.userId = :uid")
    Optional<ConversationRead> findForUser(@Param("cid") long conversationId, @Param("uid") long userId);

    /** 游标只进不退：last_read_message_id 取 max(现值, 上报值)，原子 upsert。 */
    @Modifying
    @Query(value =
            "insert into conversation_read (conversation_id, user_id, last_read_message_id, updated_at) " +
            "values (:cid, :uid, :msg, now()) " +
            "on conflict (conversation_id, user_id) do update " +
            "set last_read_message_id = greatest(conversation_read.last_read_message_id, :msg), " +
            "updated_at = now()",
            nativeQuery = true)
    int advanceCursor(@Param("cid") long conversationId, @Param("uid") long userId, @Param("msg") long messageId);
}
