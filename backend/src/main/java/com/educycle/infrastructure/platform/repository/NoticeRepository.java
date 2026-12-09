package com.educycle.infrastructure.platform.repository;

import com.educycle.infrastructure.persistence.CrudMapper;
import com.educycle.infrastructure.platform.domain.Notice;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Optional;

@Mapper
public interface NoticeRepository extends CrudMapper<Notice> {
    @Select("SELECT * FROM notice ORDER BY published_at DESC")
    List<Notice> findAllByOrderByPublishedAtDesc();

    @Select("SELECT * FROM notice WHERE is_current = TRUE LIMIT 1")
    Optional<Notice> findFirstByIsCurrentTrue();

    @Update("UPDATE notice SET is_current = FALSE WHERE is_current = TRUE")
    void clearCurrent();
}
