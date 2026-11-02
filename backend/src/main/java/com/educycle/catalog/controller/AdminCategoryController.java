package com.educycle.catalog.controller;

import com.educycle.catalog.dto.CategoryDto;
import com.educycle.catalog.service.CategoryService;
import com.educycle.infrastructure.web.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 后台品类配置（03 §2.2，REVIEWER 或 ADMIN）。 */
@RestController
@RequestMapping("/api/v1/admin/categories")
public class AdminCategoryController {

    private final CategoryService service;

    public AdminCategoryController(CategoryService service) {
        this.service = service;
    }

    /** 品类完整配置列表。 */
    @GetMapping
    public List<CategoryDto.AdminView> list() {
        return service.adminList();
    }

    /** 新增品类；code 唯一。 */
    @PostMapping
    public ResponseEntity<CategoryDto.AdminView> create(@Valid @RequestBody CategoryDto.CreateRequest request) {
        return ResponseEntity.status(201)
                .body(service.create(request, CurrentUser.require().id()));
    }

    /** 更新品类配置：租售开关、属性定义、检查模板、参考参数、排序；记审计。 */
    @PutMapping("/{id}")
    public CategoryDto.AdminView update(@PathVariable("id") Long id,
                                        @Valid @RequestBody CategoryDto.UpdateRequest request) {
        return service.update(id, request, CurrentUser.require().id());
    }
}
