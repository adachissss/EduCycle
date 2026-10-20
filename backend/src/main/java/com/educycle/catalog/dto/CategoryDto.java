package com.educycle.catalog.dto;

import com.educycle.catalog.domain.Category;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.util.List;
import java.util.Map;

/** 品类接口 DTO（03 §2.1/§2.2）。 */
public final class CategoryDto {

    /** 学生端：发布表单渲染（03 §2.1 GET /categories）。 */
    public record StudentView(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String code,
            String name,
            boolean saleEnabled,
            boolean rentalEnabled,
            List<Map<String, Object>> attributeSchema) {

        public static StudentView of(Category c) {
            return new StudentView(c.getId(), c.getCode(), c.getName(),
                    c.getSaleEnabled(), c.getRentalEnabled(), c.getAttributeSchema());
        }
    }

    /** 管理端：完整配置。 */
    public record AdminView(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String code,
            String name,
            boolean saleEnabled,
            boolean rentalEnabled,
            List<Map<String, Object>> attributeSchema,
            List<String> handoverTemplate,
            Map<String, Object> referencePrice,
            int sort) {

        public static AdminView of(Category c) {
            return new AdminView(c.getId(), c.getCode(), c.getName(),
                    c.getSaleEnabled(), c.getRentalEnabled(), c.getAttributeSchema(),
                    c.getHandoverTemplate(), c.getReferencePrice(), c.getSort());
        }
    }

    /** 管理端更新请求：字段缺省不变更（code/name 不可改）。 */
    public record UpdateRequest(
            Boolean saleEnabled,
            Boolean rentalEnabled,
            List<Map<String, Object>> attributeSchema,
            List<String> handoverTemplate,
            Map<String, Object> referencePrice,
            Integer sort) {
    }

    private CategoryDto() {
    }
}
