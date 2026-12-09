package com.educycle.messaging.domain;

import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;
import java.time.Instant;

/** 会话已读游标（04 §1）：未读数 = 会话内 id &gt; last_read_message_id 的消息条数。 */
@Getter
@Setter
public class ConversationRead {

    private Key id = new Key();

    private Long lastReadMessageId = 0L;

    private Instant updatedAt;

    @Getter
    @Setter
    public static class Key implements Serializable {
        private Long conversationId;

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
