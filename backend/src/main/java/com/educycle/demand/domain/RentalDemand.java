package com.educycle.demand.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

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
@Entity
@Table(name = "rental_demand")
public class RentalDemand {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "publisher_id", nullable = false)
    private Long publisherId;

    @Column(name = "category_id", nullable = false)
    private Long categoryId;

    @Column(nullable = false, length = 80)
    private String title;

    @Column(nullable = false, columnDefinition = "text")
    private String purpose = "";

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "return_date", nullable = false)
    private LocalDate returnDate;

    @Column(name = "max_daily_rent_cents", nullable = false)
    private Long maxDailyRentCents;

    /** 必要规格：key 必须来自品类 attribute_schema；商品缺失该 key 视为不满足。 */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "required_attrs", nullable = false, columnDefinition = "jsonb")
    private Map<String, String> requiredAttrs = new HashMap<>();

    /** 押金预算（软条件，仅提示不拦截），可空 */
    @Column(name = "deposit_budget_cents")
    private Long depositBudgetCents;

    @Column(name = "meeting_place_id")
    private Long meetingPlaceId;

    /** 学生自行填写的偏好面交地点；与 meetingPlaceId 二选一。 */
    @Column(name = "meeting_place_text", length = 40)
    private String meetingPlaceText;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private DemandStatus status = DemandStatus.DRAFT;

    @Column(name = "review_reason", length = 255)
    private String reviewReason;

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    /** 有效期 = return_date + 7 天（创建时计算）；定时任务将过期 ACTIVE 置 EXPIRED。 */
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
