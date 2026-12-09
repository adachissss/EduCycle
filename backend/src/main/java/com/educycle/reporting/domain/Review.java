package com.educycle.reporting.domain;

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
 * 完成订单互评（09 §1）：每人每单一次（uk_review），评价对象只能是对方；
 * status=HIDDEN 为后台治理隐藏，学生端不可见。
 */
@Getter
@Setter
@TableName(value = "review", autoResultMap = true)
public class Review {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long orderId;

    private Long reviewerId;

    private Long targetId;

    private Integer score;

    private String content = "";

    private ReviewStatus status = ReviewStatus.VISIBLE;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;
}
