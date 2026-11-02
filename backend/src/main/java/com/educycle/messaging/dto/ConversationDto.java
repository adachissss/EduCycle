package com.educycle.messaging.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;

/** 会话接口 DTO（04 §2.1/§2.2）。 */
public final class ConversationDto {

    public record Partner(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String nickname,
            @JsonSerialize(using = ToStringSerializer.class) Long avatarFileId) {
    }

    public record ItemRef(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String title,
            @JsonSerialize(using = ToStringSerializer.class) Long imageFileId) {
    }

    /** 订单摘要（05 前 orderNo/orderType/stage 为 null）。 */
    public record OrderRef(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String orderNo,
            String orderType,
            String stage) {
    }

    /** 来源求租（物主主动联系求租者建立的会话）；无则 null。 */
    public record SourceDemandRef(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String title,
            String status,
            /** 发布者（求租者）用户 ID：区分本人是求租者还是联系人物主。 */
            @JsonSerialize(using = ToStringSerializer.class) Long publisherId) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LastMessage(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String type,
            String text,
            @JsonSerialize(using = ToStringSerializer.class) Long fileId,
            boolean hidden,
            Instant createdAt) {
    }

    /** 学生端会话列表项（04 §2.1）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ListItem(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String kind,
            Partner partner,
            ItemRef item,
            OrderRef order,
            SourceDemandRef sourceDemand,
            LastMessage lastMessage,
            long unreadCount,
            String status) {
    }

    /** 后台会话排查列表项（04 §2.2，双参与者）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AdminListItem(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String kind,
            Partner participant1,
            Partner participant2,
            ItemRef item,
            OrderRef order,
            SourceDemandRef sourceDemand,
            LastMessage lastMessage,
            String status,
            Instant createdAt) {
    }

    /** 全局聊天未读：count=未读消息数，conversationCount=未读会话数（与列表同口径）。 */
    public record UnreadCountResponse(long count, long conversationCount) {
    }

    /** POST /conversations 获取或创建会话（kind 与 itemId/orderId 匹配，二选一）。 */
    public record CreateRequest(
            @jakarta.validation.constraints.NotBlank String kind,
            @JsonSerialize(using = ToStringSerializer.class) Long itemId,
            @JsonSerialize(using = ToStringSerializer.class) Long orderId,
            /** 来源求租：从需求匹配进入商品会话时携带，固化到会话上。 */
            @JsonSerialize(using = ToStringSerializer.class) Long sourceDemandId) {
    }

    private ConversationDto() {
    }
}
