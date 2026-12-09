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

/**
 * 款项（05 §3.6）：平台不托管资金，“已结清”= 付款方 DECLARED + 收款方 CONFIRMED + 无争议。
 * 核心款项（货款/租金/押金/约定服务费）由系统按快照创建，金额不可改，调整一律新增款项。
 */
@Getter
@Setter
@TableName(value = "fund_record", autoResultMap = true)
public class FundRecord {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long orderId;

    private FundType fundType;

    private Long payerId;

    private Long payeeId;

    private Long amountCents;

    private SettlementMethod settlement = SettlementMethod.OFFLINE;

    private DueContext dueContext = DueContext.AT_HANDOVER;

    /** 押金抵扣指向的押金款项（DEPOSIT_OFFSET） */
    private Long againstFundId;

    /** 由预约变更生成的款项（不可撤回，05 §3.4/§3.6）。 */
    private Long sourceChangeId;

    private String note = "";

    private Boolean disputed = false;

    /** 直接创建者（协商款项可撤回的前提） */
    private Long createdBy;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;
}
