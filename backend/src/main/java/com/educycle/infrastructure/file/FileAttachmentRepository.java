package com.educycle.infrastructure.file;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.infrastructure.persistence.CrudMapper;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface FileAttachmentRepository extends CrudMapper<FileAttachment> {
    default List<FileAttachment> findByFileId(Long fileId) {
        return selectList(Wrappers.<FileAttachment>lambdaQuery().eq(FileAttachment::getFileId, fileId));
    }

    @Select("SELECT EXISTS(SELECT 1 FROM file_attachment WHERE file_id = #{fileId} AND business_type = #{businessType} AND business_id = #{businessId})")
    boolean existsByFileIdAndBusinessTypeAndBusinessId(@Param("fileId") Long fileId, @Param("businessType") String businessType,
                                                       @Param("businessId") Long businessId);

    default long countByFileId(Long fileId) {
        return selectCount(Wrappers.<FileAttachment>lambdaQuery().eq(FileAttachment::getFileId, fileId));
    }

    @Delete("DELETE FROM file_attachment WHERE file_id = #{fileId} AND business_type = #{businessType} AND business_id = #{businessId}")
    void deleteByFileIdAndBusinessTypeAndBusinessId(@Param("fileId") Long fileId, @Param("businessType") String businessType,
                                                     @Param("businessId") Long businessId);

    @Select("SELECT business_id FROM file_attachment WHERE file_id = #{fileId} AND business_type = #{businessType}")
    List<Long> findBusinessIdsByFileIdAndBusinessType(@Param("fileId") Long fileId, @Param("businessType") String businessType);

    record FileRef(long businessId, long fileId) {}

    List<FileRef> findFileRefs(@Param("businessType") String businessType, @Param("businessIds") List<Long> businessIds);

    /** 保留调用方使用的 [businessId, fileId] 结构；数据库结果由具名类型接收。 */
    default List<Object[]> findFileIdsByBusinessTypeAndBusinessIdIn(String businessType, List<Long> businessIds) {
        if (businessIds.isEmpty()) return List.of();
        return findFileRefs(businessType, businessIds).stream()
                .map(row -> new Object[]{row.businessId(), row.fileId()}).toList();
    }

    default List<FileAttachment> findByBusinessTypeAndBusinessId(String businessType, Long businessId) {
        return selectList(Wrappers.<FileAttachment>lambdaQuery().eq(FileAttachment::getBusinessType, businessType)
                .eq(FileAttachment::getBusinessId, businessId));
    }

    @Update("UPDATE file_attachment SET sort = #{sort} WHERE file_id = #{fileId} AND business_type = #{businessType} AND business_id = #{businessId}")
    void updateSort(@Param("fileId") Long fileId, @Param("businessType") String businessType,
                    @Param("businessId") Long businessId, @Param("sort") int sort);
}
