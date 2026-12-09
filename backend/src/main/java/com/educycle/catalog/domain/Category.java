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
 * 品类配置（03 §1）：属性定义、基础检查模板、参考参数。
 * 配置修改只影响后续行为，不覆盖已有订单快照与已生成交接单。
 */
@Getter
@Setter
@TableName(value = "category", autoResultMap = true)
public class Category {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String code;

    private String name;

    private Boolean saleEnabled = true;

    private Boolean rentalEnabled = true;

    /** 属性定义：[{key, label, type: text|select, options?, required}] */
    @TableField(typeHandler = JsonColumn.Objects.class)
    private List<Map<String, Object>> attributeSchema = new ArrayList<>();

    /** 基础检查项文案（交接单模板，05 使用） */
    @TableField(typeHandler = JsonColumn.Strings.class)
    private List<String> handoverTemplate = new ArrayList<>();

    /** 参考参数：{saleRange:[min,max], dailyRentRange:[min,max]}（分），非成交价 */
    @TableField(typeHandler = JsonColumn.ObjectMap.class)
    private Map<String, Object> referencePrice = new HashMap<>();

    private Integer sort = 0;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;
}
