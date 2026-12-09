package com.educycle.catalog.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.catalog.domain.Category;
import com.educycle.infrastructure.persistence.CrudMapper;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;
import java.util.Optional;

@Mapper
public interface CategoryRepository extends CrudMapper<Category> {

    default List<Category> findAllByOrderBySortAsc() {
        return selectList(Wrappers.<Category>lambdaQuery().orderByAsc(Category::getSort));
    }

    default Optional<Category> findByCode(String code) {
        return Optional.ofNullable(selectOne(Wrappers.<Category>lambdaQuery().eq(Category::getCode, code)));
    }
}
