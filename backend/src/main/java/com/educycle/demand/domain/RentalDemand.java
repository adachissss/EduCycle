package com.educycle.demand.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.educycle.infrastructure.persistence.JsonColumn;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/**
 * 求租需求（08 §1）：按品类 + 必要规格 + 日租预算描述需求；
 * 匹配基于 catalog 真实可用商品，候选不锁定物品（下单时由 05 占用）。
 */
@Getter
@Setter
@TableName(value = "rental_demand", autoResultMap = true)
public class RentalDemand {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long publisherId;

    private Long categoryId;

    private String title;

    private String purpose = "";

    private LocalDate startDate;

    private LocalDate returnDate;

    private Long maxDailyRentCents;

    /** 必要规格：key 必须来自品类 attribute_schema；商品缺失该 key 视为不满足。 */
    @TableField(typeHandler = JsonColumn.StringMap.class)
    private Map<String, String> requiredAttrs = new HashMap<>();

    /** 押金预算（软条件，仅提示不拦截），可空 */
    private Long depositBudgetCents;

    private Long meetingPlaceId;

    /** 学生自行填写的偏好面交地点；与 meetingPlaceId 二选一。 */
    private String meetingPlaceText;

    private DemandStatus status = DemandStatus.DRAFT;

    private String reviewReason;

    private Long reviewedBy;

    private Instant reviewedAt;

    /** 有效期 = return_date + 7 天（创建时计算）；定时任务将过期 ACTIVE 置 EXPIRED。 */
    private Instant expiresAt;

    private Instant resolvedAt;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;
}
