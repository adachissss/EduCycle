package com.educycle.catalog.domain;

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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 商品（03 §1）：一件实物，库存恒为 1；“仅出售/仅出租/租售皆可”由 forSale/forRent 表达。
 * 图片存 file_attachment（business_type='item_image'，按 sort 排序，最多 9 张）。
 * search_text 为数据库生成列，供列表按标题和描述搜索。
 */
@Getter
@Setter
@TableName(value = "item", autoResultMap = true)
public class Item {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 物主（不加外键，service 层校验，02 §1 约定） */
    private Long ownerId;

    private Long categoryId;

    private String title;

    private String description = "";

    private ConditionGrade conditionGrade;

    private String flaws = "";

    /** 配件清单：发布时填写，交接时逐项核对 */
    @TableField(typeHandler = JsonColumn.Strings.class)
    private List<String> accessories = new ArrayList<>();

    private Boolean forSale = false;

    private Long salePriceCents;

    private Boolean forRent = false;

    private Long dailyRentCents;

    private Long depositCents = 0L;

    private Integer minRentDays;

    private Integer maxRentDays;

    /** 租赁归还后的清洁等服务费（分），发布时明示；0 表示不提供 */
    private Long serviceFeeCents = 0L;

    private String serviceFeeNote = "";

    /** 品类属性（按 attribute_schema 校验） */
    @TableField(typeHandler = JsonColumn.ObjectMap.class)
    private Map<String, Object> attrs = new HashMap<>();

    private ReviewStatus reviewStatus = ReviewStatus.DRAFT;

    private String reviewReason;

    private Long reviewedBy;

    private Instant reviewedAt;

    private Availability availability = Availability.AVAILABLE;

    /** 首次审核通过时间 */
    private Instant publishedAt;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;

    /** 交易中（不可编辑/不可下架/不可再占用，由 05 流转）。 */
    public boolean inTrade() {
        return availability == Availability.OCCUPIED
                || availability == Availability.RENTING_OUT
                || availability == Availability.SOLD;
    }
}
