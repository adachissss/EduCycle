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
 * 会话（04 §1）：固定两人，participant1_id &lt; participant2_id 保证唯一表示。
 * ITEM 会话按“商品 + 两人”去重；ORDER 会话按订单唯一（05 建单时同事务创建）。
 * 不通过发送聊天改变订单状态（订单动作走 05）。
 */
@Getter
@Setter
@TableName(value = "conversation", autoResultMap = true)
public class Conversation {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Kind kind;

    /** ITEM 会话：关联商品（05 前无 ORDER 会话，itemId 可空） */
    private Long itemId;

    /** ORDER 会话：关联订单（trade_order 在 V3 创建，不加外键，服务层校验） */
    private Long orderId;

    /** 来源求租需求（物主主动联系求租者建立会话时写入；需求结束后仍可聊天）。 */
    private Long sourceDemandId;

    private Long participant1Id;

    private Long participant2Id;

    private Status status = Status.ACTIVE;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;

    public boolean isParticipant(long userId) {
        return participant1Id.equals(userId) || participant2Id.equals(userId);
    }

    public long otherParticipant(long userId) {
        return participant1Id.equals(userId) ? participant2Id : participant1Id;
    }

    public enum Kind {
        ITEM,
        ORDER,
        /** 求租沟通：来源需求固定、无商品；选定商品后转到 ITEM 会话谈交易。 */
        DEMAND
    }

    public enum Status {
        ACTIVE,
        CLOSED
    }
}
