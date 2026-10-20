package com.educycle.infrastructure.file;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface FileAttachmentRepository extends JpaRepository<FileAttachment, Long> {

    List<FileAttachment> findByFileId(Long fileId);

    boolean existsByFileIdAndBusinessTypeAndBusinessId(Long fileId, String businessType, Long businessId);

    long countByFileId(Long fileId);

    void deleteByFileIdAndBusinessTypeAndBusinessId(Long fileId, String businessType, Long businessId);
}
