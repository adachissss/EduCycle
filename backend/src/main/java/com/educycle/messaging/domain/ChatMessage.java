package com.educycle.messaging.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * 聊天消息（04 §1）：内容不可修改（无编辑接口）；
 * HIDDEN 为后台隐藏违规内容，学生端见“该消息已被隐藏”，后台排查可见原文。
 * clientMsgId 幂等：同一会话内同一 key 重发返回原消息，同 key 不同内容 → DUPLICATE_CLIENT_KEY。
 */
@Getter
@Setter
@TableName(value = "chat_message", autoResultMap = true)
public class ChatMessage {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long conversationId;

    private Long senderId;

    private ContentType contentType = ContentType.TEXT;

    private String text;

    /** IMAGE 消息：chat_image 用途文件，发送时同事务绑定 */
    private Long fileId;

    /** TRADE 消息：关联 order_event 行（交易卡片，服务端写入） */
    private Long tradeEventId;

    private String clientMsgId;

    private Status status = Status.VISIBLE;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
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
