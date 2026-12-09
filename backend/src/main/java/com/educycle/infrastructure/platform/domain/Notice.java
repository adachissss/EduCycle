package com.educycle.infrastructure.platform.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** 交易与租赁须知版本（同一时间仅一条 is_current，01 §1）。 */
@Getter
@Setter
@TableName(value = "notice", autoResultMap = true)
public class Notice {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String title;

    private String content;

    private Boolean isCurrent = false;

    private Long publishedBy;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant publishedAt;
}
