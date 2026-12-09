package com.educycle.trade.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** 款项确认行（05 §1）：每 (fund, user) 一条；付款方 DECLARED、收款方 CONFIRMED。 */
@Getter
@Setter
@TableName(value = "fund_confirmation", autoResultMap = true)
public class FundConfirmation {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long fundId;

    private Long userId;

    private FundConfirmState state;

    private String note = "";

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;
}
