package com.educycle.infrastructure.file;

import com.educycle.infrastructure.persistence.CrudMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Mapper
public interface FileObjectRepository extends CrudMapper<FileObject> {
    @Select("SELECT * FROM file_object WHERE id = #{id} FOR UPDATE")
    Optional<FileObject> lockById(@Param("id") Long id);

    List<FileObject> findExpiredUnreferenced(@Param("now") Instant now);

    @Update("UPDATE file_object SET retention_until = NULL WHERE id = #{id}")
    int clearRetentionUntil(@Param("id") long id);

    int releaseIfUnreferenced(@Param("id") long id, @Param("now") Instant now);
}
