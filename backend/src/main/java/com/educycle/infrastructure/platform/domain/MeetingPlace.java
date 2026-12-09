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

/** 面交点（01 §1）。 */
@Getter
@Setter
@TableName(value = "meeting_place", autoResultMap = true)
public class MeetingPlace {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String name;

    private String area = "";

    private String note = "";

    private Boolean active = true;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;
}
