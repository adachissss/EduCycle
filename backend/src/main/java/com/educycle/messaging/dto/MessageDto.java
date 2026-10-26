package com.educycle.messaging.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/** 消息接口 DTO（04 §2.1/§2.2）。 */
public final class MessageDto {

    /**
     * 消息（学生端：HIDDEN 消息 text/fileId/trade 为 null；后台原文视图 hidden 标记 + 原文）。
     * TRADE 消息附 trade 卡片视图（订单当前最新状态；事件或订单缺失时 null，前端回退文本）。
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Message(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            @JsonSerialize(using = ToStringSerializer.class) Long senderId,
            String type,
            String text,
            @JsonSerialize(using = ToStringSerializer.class) Long fileId,
            boolean hidden,
            Instant createdAt,
            com.educycle.infrastructure.common.TradeCardPort.TradeCardView trade) {
    }

    /** 消息查询响应（04 §2.1）：messages 按 ID 正序；hasMoreOlder 表示还有更早消息。 */
    public record MessagePage(List<Message> messages, boolean hasMoreOlder) {
    }

    /** 发送消息：text 与 fileId 二选一；clientMsgId 幂等键。 */
    public record SendRequest(
            @Size(max = 2000) String text,
            @JsonSerialize(using = ToStringSerializer.class) Long fileId,
            @NotBlank @Size(max = 64) String clientMsgId) {
    }

    /** 已读（04 §2.1）。 */
    public record ReadRequest(@jakarta.validation.constraints.NotNull
                              @JsonSerialize(using = ToStringSerializer.class) Long messageId) {
    }

    /** 后台隐藏消息（04 §2.2）。 */
    public record HideRequest(@NotBlank @Size(max = 255) String reason) {
    }

    private MessageDto() {
    }
}
