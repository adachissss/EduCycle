package com.educycle.infrastructure.platform.repository;

import com.educycle.infrastructure.persistence.CrudMapper;
import com.educycle.infrastructure.platform.domain.MeetingPlace;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface MeetingPlaceRepository extends CrudMapper<MeetingPlace> {
    @Select("SELECT * FROM meeting_place WHERE active = TRUE ORDER BY id ASC")
    List<MeetingPlace> findByActiveTrueOrderByIdAsc();

    @Select("SELECT * FROM meeting_place ORDER BY id ASC")
    List<MeetingPlace> findAllByOrderByIdAsc();

    @Select("SELECT EXISTS(SELECT 1 FROM meeting_place WHERE name = #{name})")
    boolean existsByName(@Param("name") String name);
}
