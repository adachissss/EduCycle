package com.educycle.support.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;

@Getter @Setter @TableName(value = "support_ticket", autoResultMap = true)
public class SupportTicket {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String clientRequestId;
    private TicketCategory category;
    private String title;
    private String pagePath;
    private TicketStatus status = TicketStatus.OPEN;
    private int version;
    private int messageCount;
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();
}
