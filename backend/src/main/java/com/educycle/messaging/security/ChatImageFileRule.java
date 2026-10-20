package com.educycle.messaging.security;

import com.educycle.infrastructure.file.FileAccessRule;
import com.educycle.messaging.repository.ChatMessageRepository;
import com.educycle.messaging.repository.ConversationRepository;
import org.springframework.stereotype.Component;

/**
 * 聊天图片读规则（04 §2）：绑定 chat_message 后，
 * 仅会话参与人可读（经 messageId → conversationId → isParticipant）。
 */
@Component
public class ChatImageFileRule implements FileAccessRule {

    public static final String BUSINESS_TYPE = "chat_image";

    private final ChatMessageRepository messageRepository;
    private final ConversationRepository conversationRepository;

    public ChatImageFileRule(ChatMessageRepository messageRepository,
                             ConversationRepository conversationRepository) {
        this.messageRepository = messageRepository;
        this.conversationRepository = conversationRepository;
    }

    @Override
    public String businessType() {
        return BUSINESS_TYPE;
    }

    @Override
    public boolean canRead(long fileId, long userId) {
        return messageRepository.findConversationIdByFileId(fileId)
                .map(conversationId -> conversationRepository.isParticipant(conversationId, userId))
                .orElse(false);
    }
}
