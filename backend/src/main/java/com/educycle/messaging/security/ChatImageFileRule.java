package com.educycle.messaging.security;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.infrastructure.file.FileAccessRule;
import com.educycle.messaging.domain.ChatMessage;
import com.educycle.messaging.repository.ChatMessageRepository;
import com.educycle.messaging.repository.ConversationRepository;
import org.springframework.stereotype.Component;

/**
 * 聊天图片读规则（04 §2）：绑定 chat_message 后，
 * VISIBLE 消息会话参与人可读；HIDDEN 消息仅后台可读原文（发送者也不可见）。
 */
@Component
public class ChatImageFileRule implements FileAccessRule {

    public static final String BUSINESS_TYPE = "chat_image";

    private final ChatMessageRepository messageRepository;
    private final ConversationRepository conversationRepository;
    private final AppUserRepository userRepository;

    public ChatImageFileRule(ChatMessageRepository messageRepository,
                             ConversationRepository conversationRepository,
                             AppUserRepository userRepository) {
        this.messageRepository = messageRepository;
        this.conversationRepository = conversationRepository;
        this.userRepository = userRepository;
    }

    @Override
    public String businessType() {
        return BUSINESS_TYPE;
    }

    @Override
    public boolean canRead(long fileId, long userId) {
        ChatMessage message = messageRepository.findByFileId(fileId).orElse(null);
        if (message == null) {
            return false;
        }
        boolean backend = userRepository.findById(userId)
                .map(user -> user.getRole().isBackend())
                .orElse(false);
        if (message.getStatus() != ChatMessage.Status.VISIBLE) {
            return backend;
        }
        return conversationRepository.isParticipant(message.getConversationId(), userId) || backend;
    }
}
