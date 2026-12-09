package com.educycle.feedback.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** 快捷匿名反馈：不保存提交者、IP 或客户端信息。 */
@Getter
@Setter
@TableName(value = "user_feedback", autoResultMap = true)
public class UserFeedback {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private FeedbackCategory category;

    private String content;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;
}
