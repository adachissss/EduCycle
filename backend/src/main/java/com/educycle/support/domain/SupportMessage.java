package com.educycle.support.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.educycle.infrastructure.persistence.JsonColumn;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Getter @Setter @TableName(value = "support_message", autoResultMap = true)
public class SupportMessage {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long ticketId;
    private Long authorId;
    private boolean adminReply;
    private String content;
    @TableField(typeHandler = JsonColumn.Longs.class)
    private List<Long> fileIds = new ArrayList<>();
    private TicketStatus status;
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt = Instant.now();
}
