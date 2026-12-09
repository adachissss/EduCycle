package com.educycle.ledger.domain;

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
 * 平台服务收支台账（07 §1）：只记录“谁、以什么身份、多少金额、谁确认”；
 * 不对接支付、不持有余额；押金与物主收入（货款/租金）不进入本表。
 */
@Getter
@Setter
@TableName(value = "service_ledger", autoResultMap = true)
public class ServiceLedger {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 服务项目名称（INCOME 取款项说明；EXPENSE 为录入名称，1–64） */
    private String itemName;

    private LedgerDirection direction;

    private Long amountCents;

    private Long orderId;

    /** 来源款项；同一业务来源唯一入账（uk_ledger_fund） */
    private Long fundId;

    private Long providerId;

    private Long payeeId;

    /** 确认人：INCOME 为收款确认的平台账号；EXPENSE 为录入的后台账号 */
    private Long confirmedBy;

    private Long evidenceFileId;

    private String note = "";

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;
}
