package com.educycle.messaging.repository;

import com.educycle.messaging.domain.ConversationRead;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ConversationReadRepository extends JpaRepository<ConversationRead, ConversationRead.Key> {

    @Query("select r from ConversationRead r where r.id.conversationId = :cid and r.id.userId = :uid")
    Optional<ConversationRead> findForUser(@Param("cid") long conversationId, @Param("uid") long userId);
}
