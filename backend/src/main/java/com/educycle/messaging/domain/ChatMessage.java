package com.educycle.messaging.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/**
 * 聊天消息（04 §1）：内容不可修改（无编辑接口）；
 * HIDDEN 为后台隐藏违规内容，学生端见“该消息已被隐藏”，后台排查可见原文。
 * clientMsgId 幂等：同一会话内同一 key 重发返回原消息，同 key 不同内容 → DUPLICATE_CLIENT_KEY。
 */
@Getter
@Setter
@Entity
@Table(name = "chat_message")
public class ChatMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "conversation_id", nullable = false)
    private Long conversationId;

    @Column(name = "sender_id", nullable = false)
    private Long senderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "content_type", nullable = false, length = 8)
    private ContentType contentType = ContentType.TEXT;

    @Column(columnDefinition = "text")
    private String text;

    /** IMAGE 消息：chat_image 用途文件，发送时同事务绑定 */
    @Column(name = "file_id")
    private Long fileId;

    /** TRADE 消息：关联 order_event 行（交易卡片，服务端写入） */
    @Column(name = "trade_event_id")
    private Long tradeEventId;

    @Column(name = "client_msg_id", nullable = false, length = 64)
    private String clientMsgId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 8)
    private Status status = Status.VISIBLE;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public enum ContentType {
        TEXT,
        IMAGE,
        /** 交易卡片：交易服务写入，按 trade_event_id 富化展示 */
        TRADE
    }

    public enum Status {
        VISIBLE,
        HIDDEN
    }
}
