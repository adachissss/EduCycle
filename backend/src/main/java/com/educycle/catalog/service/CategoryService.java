package com.educycle.catalog.service;

import com.educycle.catalog.dto.CategoryDto;

import java.util.List;

/** 品类配置（03 §2.1/§2.2）：学生端表单渲染 + 后台维护。修改不影响已生成数据。 */
public interface CategoryService {

    /** 学生端：发布表单渲染（按 sort 排序）。 */
    List<CategoryDto.StudentView> studentList();

    /** 管理端：完整配置列表。 */
    List<CategoryDto.AdminView> adminList();

    /** 管理端：新增品类（code 唯一，默认启用租售），记审计。 */
    CategoryDto.AdminView create(CategoryDto.CreateRequest request, Long adminId);

    /** 管理端：更新品类配置（code/name 不可改），记审计。 */
    CategoryDto.AdminView update(Long categoryId, CategoryDto.UpdateRequest request, Long adminId);
}
