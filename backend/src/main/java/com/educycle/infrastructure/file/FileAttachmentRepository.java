package com.educycle.infrastructure.file;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface FileAttachmentRepository extends JpaRepository<FileAttachment, Long> {

    List<FileAttachment> findByFileId(Long fileId);

    List<FileAttachment> findByBusinessTypeAndBusinessId(String businessType, Long businessId);

    @Query("select a from FileAttachment a where a.file.id = :fileId and a.businessType = :businessType " +
            "and a.businessId = :businessId")
    List<FileAttachment> findMatches(Long fileId, String businessType, Long businessId);

    boolean existsByFileIdAndBusinessTypeAndBusinessId(Long fileId, String businessType, Long businessId);

    long countByFileId(Long fileId);

    void deleteByFileId(Long fileId);
}
