package com.educycle.messaging.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.UpdateTimestamp;

import java.io.Serializable;
import java.time.Instant;

/** 会话已读游标（04 §1）：未读数 = 会话内 id &gt; last_read_message_id 的消息条数。 */
@Getter
@Setter
@Entity
@Table(name = "conversation_read")
public class ConversationRead {

    @EmbeddedId
    private Key id = new Key();

    @Column(name = "last_read_message_id", nullable = false)
    private Long lastReadMessageId = 0L;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Embeddable
    @Getter
    @Setter
    public static class Key implements Serializable {
        @Column(name = "conversation_id")
        private Long conversationId;

        @Column(name = "user_id")
        private Long userId;

        public Key() {
        }

        public Key(Long conversationId, Long userId) {
            this.conversationId = conversationId;
            this.userId = userId;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Key key)) {
                return false;
            }
            return java.util.Objects.equals(conversationId, key.conversationId)
                    && java.util.Objects.equals(userId, key.userId);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(conversationId, userId);
        }
    }
}
