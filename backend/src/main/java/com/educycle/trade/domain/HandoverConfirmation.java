package com.educycle.trade.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.IdType;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** 交接确认行（05 §3.5）：绑定所属修订，任何情况下不删除；对方确认后冻结。 */
@Getter
@Setter
@TableName(value = "handover_confirmation", autoResultMap = true)
public class HandoverConfirmation {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long handoverId;

    private Long userId;

    private Instant confirmedAt = Instant.now();
}
