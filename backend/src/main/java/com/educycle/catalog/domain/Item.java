package com.educycle.catalog.domain;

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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 商品（03 §1）：一件实物，库存恒为 1；“仅出售/仅出租/租售皆可”由 forSale/forRent 表达。
 * 图片存 file_attachment（business_type='item_image'，按 sort 排序，最多 9 张）。
 * search_text 为数据库生成列（title || ' ' || description），列表 ILIKE 检索用，不映射。
 */
@Getter
@Setter
@Entity
@Table(name = "item")
public class Item {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 物主（不加外键，service 层校验，02 §1 约定） */
    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "category_id", nullable = false)
    private Long categoryId;

    @Column(nullable = false, length = 80)
    private String title;

    @Column(nullable = false, columnDefinition = "text")
    private String description = "";

    @Enumerated(EnumType.STRING)
    @Column(name = "condition_grade", nullable = false, length = 16)
    private ConditionGrade conditionGrade;

    @Column(nullable = false, columnDefinition = "text")
    private String flaws = "";

    /** 配件清单：发布时填写，交接时逐项核对 */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private List<String> accessories = new ArrayList<>();

    @Column(name = "for_sale", nullable = false)
    private Boolean forSale = false;

    @Column(name = "sale_price_cents")
    private Long salePriceCents;

    @Column(name = "for_rent", nullable = false)
    private Boolean forRent = false;

    @Column(name = "daily_rent_cents")
    private Long dailyRentCents;

    @Column(name = "deposit_cents", nullable = false)
    private Long depositCents = 0L;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "min_rent_days")
    private Integer minRentDays;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "max_rent_days")
    private Integer maxRentDays;

    /** 租赁归还后的清洁等服务费（分），发布时明示；0 表示不提供 */
    @Column(name = "service_fee_cents", nullable = false)
    private Long serviceFeeCents = 0L;

    @Column(name = "service_fee_note", nullable = false, length = 128)
    private String serviceFeeNote = "";

    /** 品类属性（按 attribute_schema 校验） */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> attrs = new HashMap<>();

    @Enumerated(EnumType.STRING)
    @Column(name = "review_status", nullable = false, length = 16)
    private ReviewStatus reviewStatus = ReviewStatus.DRAFT;

    @Column(name = "review_reason", length = 255)
    private String reviewReason;

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Availability availability = Availability.AVAILABLE;

    /** 首次审核通过时间 */
    @Column(name = "published_at")
    private Instant publishedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** 交易中（不可编辑/不可下架/不可再占用，由 05 流转）。 */
    public boolean inTrade() {
        return availability == Availability.OCCUPIED
                || availability == Availability.RENTING_OUT
                || availability == Availability.SOLD;
    }
}
