package com.educycle.infrastructure.file;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface FileAttachmentRepository extends JpaRepository<FileAttachment, Long> {

    List<FileAttachment> findByFileId(Long fileId);

    boolean existsByFileIdAndBusinessTypeAndBusinessId(Long fileId, String businessType, Long businessId);

    long countByFileId(Long fileId);

    void deleteByFileIdAndBusinessTypeAndBusinessId(Long fileId, String businessType, Long businessId);

    /** 文件绑定的业务对象 ID 列表（FileAccessRule 判定读权限用）。 */
    @Query("select a.businessId from FileAttachment a where a.file.id = :fileId and a.businessType = :businessType")
    List<Long> findBusinessIdsByFileIdAndBusinessType(@Param("fileId") Long fileId,
                                                      @Param("businessType") String businessType);

    /** 批量取业务对象绑定的文件 ID（按 sort 排序；列表首图富化用）。行 = [businessId, fileId]。 */
    @Query(value =
            "select business_id, file_id from file_attachment " +
            "where business_type = :businessType and business_id in :businessIds " +
            "order by sort, file_id",
            nativeQuery = true)
    List<Object[]> findFileIdsByBusinessTypeAndBusinessIdIn(@Param("businessType") String businessType,
                                                            @Param("businessIds") List<Long> businessIds);

    List<FileAttachment> findByBusinessTypeAndBusinessId(String businessType, Long businessId);

    @Modifying
    @Query("update FileAttachment a set a.sort = :sort " +
            "where a.file.id = :fileId and a.businessType = :businessType and a.businessId = :businessId")
    void updateSort(@Param("fileId") Long fileId, @Param("businessType") String businessType,
                    @Param("businessId") Long businessId, @Param("sort") int sort);
}
