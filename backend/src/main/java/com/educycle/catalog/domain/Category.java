package com.educycle.catalog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * 品类配置（03 §1）：属性定义、基础检查模板、参考参数。
 * 配置修改只影响后续行为，不覆盖已有订单快照与已生成交接单。
 */
@Getter
@Setter
@Entity
@Table(name = "category")
public class Category {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 32)
    private String code;

    @Column(nullable = false, length = 64)
    private String name;

    @Column(name = "sale_enabled", nullable = false)
    private Boolean saleEnabled = true;

    @Column(name = "rental_enabled", nullable = false)
    private Boolean rentalEnabled = true;

    /** 属性定义：[{key, label, type: text|select, options?, required}] */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "attribute_schema", nullable = false, columnDefinition = "jsonb")
    private List<Map<String, Object>> attributeSchema = new ArrayList<>();

    /** 基础检查项文案（交接单模板，05 使用） */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "handover_template", nullable = false, columnDefinition = "jsonb")
    private List<String> handoverTemplate = new ArrayList<>();

    /** 参考参数：{saleRange:[min,max], dailyRentRange:[min,max]}（分），非成交价 */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "reference_price", columnDefinition = "jsonb")
    private Map<String, Object> referencePrice = new HashMap<>();

    @Column(nullable = false)
    private Integer sort = 0;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
