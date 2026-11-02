package com.educycle.catalog.service;

import com.educycle.catalog.domain.Category;
import com.educycle.catalog.dto.CategoryDto;
import com.educycle.catalog.repository.CategoryRepository;
import com.educycle.infrastructure.audit.AuditActions;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 品类配置（03 §2.1/§2.2）：学生端表单渲染 + 后台维护。修改不影响已生成数据。 */
@Service
public class CategoryService {

    private static final Set<String> SCHEMA_TYPES = Set.of("text", "select");
    private static final int MAX_LINES = 20;
    private static final int MAX_OPTIONS = 24;

    private final CategoryRepository repository;
    private final AuditService auditService;

    public CategoryService(CategoryRepository repository, AuditService auditService) {
        this.repository = repository;
        this.auditService = auditService;
    }

    /** 学生端：发布表单渲染（按 sort 排序）。 */
    @Transactional(readOnly = true)
    public List<CategoryDto.StudentView> studentList() {
        return repository.findAllByOrderBySortAsc().stream()
                .map(CategoryDto.StudentView::of)
                .toList();
    }

    /** 管理端：完整配置列表。 */
    @Transactional(readOnly = true)
    public List<CategoryDto.AdminView> adminList() {
        return repository.findAllByOrderBySortAsc().stream()
                .map(CategoryDto.AdminView::of)
                .toList();
    }

    /** 管理端：新增品类（code 唯一，默认启用租售），记审计。 */
    @Transactional
    public CategoryDto.AdminView create(CategoryDto.CreateRequest request, Long adminId) {
        String code = request.code().trim().toUpperCase(java.util.Locale.ROOT);
        if (!code.matches("[A-Z][A-Z0-9_]{1,31}")) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "code 需为大写英文/数字/下划线，字母开头，2–32 位");
        }
        if (repository.findByCode(code).isPresent()) {
            throw new BizException(ErrorCode.CONFLICT, "品类 code 已存在");
        }
        String name = request.name().trim();
        if (name.isEmpty()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "品类名称必填");
        }
        boolean sale = request.saleEnabled() == null || request.saleEnabled();
        boolean rental = request.rentalEnabled() == null || request.rentalEnabled();
        if (!sale && !rental) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "品类至少保留一种交易方式");
        }
        Category c = new Category();
        c.setCode(code);
        c.setName(name);
        c.setSaleEnabled(sale);
        c.setRentalEnabled(rental);
        c.setSort(request.sort() == null ? 0 : request.sort());
        c.setAttributeSchema(request.attributeSchema() == null
                ? List.of() : validateSchema(request.attributeSchema()));
        c.setHandoverTemplate(validateTemplate(request.handoverTemplate()));
        c.setReferencePrice(request.referencePrice() == null
                ? Map.of() : validateReferencePrice(request.referencePrice()));
        repository.save(c);
        auditService.record(adminId, AuditActions.CATEGORY_CREATE, "category", c.getId());
        return CategoryDto.AdminView.of(c);
    }

    /** 管理端：更新品类配置（code/name 不可改），记审计。 */
    @Transactional
    public CategoryDto.AdminView update(Long categoryId, CategoryDto.UpdateRequest request, Long adminId) {
        Category c = repository.findById(categoryId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "品类不存在"));
        if (request.saleEnabled() != null) {
            c.setSaleEnabled(request.saleEnabled());
        }
        if (request.rentalEnabled() != null) {
            c.setRentalEnabled(request.rentalEnabled());
        }
        if (!Boolean.TRUE.equals(c.getSaleEnabled()) && !Boolean.TRUE.equals(c.getRentalEnabled())) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "品类至少保留一种交易方式");
        }
        if (request.attributeSchema() != null) {
            c.setAttributeSchema(validateSchema(request.attributeSchema()));
        }
        if (request.handoverTemplate() != null) {
            c.setHandoverTemplate(validateTemplate(request.handoverTemplate()));
        }
        if (request.referencePrice() != null) {
            c.setReferencePrice(validateReferencePrice(request.referencePrice()));
        }
        if (request.sort() != null) {
            c.setSort(request.sort());
        }
        repository.save(c);
        auditService.record(adminId, AuditActions.CATEGORY_UPDATE, "category", categoryId);
        return CategoryDto.AdminView.of(c);
    }

    /** 属性定义校验：key 唯一、label 必填、类型合法、select 必须带非空 options。 */
    private List<Map<String, Object>> validateSchema(List<Map<String, Object>> schema) {
        if (schema.size() > MAX_LINES) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "属性定义项过多");
        }
        Set<String> keys = new HashSet<>();
        for (Map<String, Object> def : schema) {
            String key = str(def.get("key"));
            if (key == null || key.isBlank()) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "属性 key 必填");
            }
            if (!keys.add(key)) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "属性 key 重复：" + key);
            }
            if (str(def.get("label")) == null) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "属性 label 必填");
            }
            String type = str(def.get("type"));
            if (!SCHEMA_TYPES.contains(type)) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "属性类型应为 text 或 select");
            }
            if ("select".equals(type)) {
                Object options = def.get("options");
                if (!(options instanceof List<?> list) || list.isEmpty() || list.size() > MAX_OPTIONS) {
                    throw new BizException(ErrorCode.VALIDATION_ERROR, "select 属性必须提供非空 options");
                }
                for (Object o : list) {
                    if (!(o instanceof String s) || s.isBlank()) {
                        throw new BizException(ErrorCode.VALIDATION_ERROR, "options 应为非空字符串");
                    }
                }
            }
        }
        return schema;
    }

    private List<String> validateTemplate(List<String> template) {
        if (template == null) {
            return List.of();
        }
        if (template.size() > MAX_LINES) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "检查模板项过多");
        }
        for (String line : template) {
            if (line == null || line.isBlank()) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "检查模板项不能为空");
            }
        }
        return template;
    }

    /** 参考参数校验：saleRange/dailyRentRange 为 [min, max] 两值数组，0 ≤ min ≤ max（分）。 */
    private Map<String, Object> validateReferencePrice(Map<String, Object> price) {
        for (String field : List.of("saleRange", "dailyRentRange")) {
            Object range = price.get(field);
            if (range == null) {
                continue;
            }
            if (!(range instanceof List<?> list) || list.size() != 2) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 应为 [min, max] 两值数组");
            }
            long min = toLong(list.get(0));
            long max = toLong(list.get(1));
            if (min < 0 || max < min) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 需满足 0 ≤ min ≤ max");
            }
        }
        return price;
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o).trim();
    }

    private static long toLong(Object o) {
        if (o instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(o));
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "参考参数应为整数（分）");
        }
    }
}
