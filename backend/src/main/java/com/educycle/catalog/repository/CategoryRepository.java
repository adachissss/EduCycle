package com.educycle.catalog.repository;

import com.educycle.catalog.domain.Category;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CategoryRepository extends JpaRepository<Category, Long> {

    List<Category> findAllByOrderBySortAsc();

    Optional<Category> findByCode(String code);
}
