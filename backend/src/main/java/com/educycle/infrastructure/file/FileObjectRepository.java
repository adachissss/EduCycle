package com.educycle.infrastructure.file;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface FileObjectRepository extends JpaRepository<FileObject, Long> {

    Optional<FileObject> findByStorageKey(String storageKey);

    /** 到期且未被任何业务绑定的文件（file-cleanup 任务）。 */
    @Query("select f from FileObject f where f.retentionUntil < :now " +
            "and not exists (select 1 from FileAttachment a where a.file.id = f.id)")
    List<FileObject> findExpiredUnreferenced(Instant now);
}
