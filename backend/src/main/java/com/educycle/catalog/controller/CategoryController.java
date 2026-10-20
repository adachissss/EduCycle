package com.educycle.catalog.controller;

import com.educycle.catalog.dto.CategoryDto;
import com.educycle.catalog.service.CategoryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 学生端品类（03 §2.1，发布表单渲染）。 */
@RestController
@RequestMapping("/api/v1/categories")
public class CategoryController {

    private final CategoryService service;

    public CategoryController(CategoryService service) {
        this.service = service;
    }

    @GetMapping
    public List<CategoryDto.StudentView> list() {
        return service.studentList();
    }
}
