package com.educycle.infrastructure.file;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/** 文件元数据（不存二进制；storage_key 指向持久化目录）。 */
@Getter
@Setter
@Entity
@Table(name = "file_object")
public class FileObject {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long uploaderId;

    /** 上传用途（FilePurpose.name()）：头像/证明等用途在绑定时校验，防止敏感材料用途混用。 */
    @Column(nullable = false, length = 32)
    private String purpose;

    @Column(nullable = false, length = 255)
    private String storageKey;

    @Column(name = "mime_type", nullable = false, length = 128)
    private String mimeType;

    @Column(name = "size_bytes", nullable = false)
    private Long sizeBytes;

    @Column(nullable = false, length = 12)
    private String visibility = "PRIVATE";

    /** 过期时间：未绑定文件 7 天后清理；绑定后由业务保留策略决定 */
    private Instant retentionUntil;

    @CreationTimestamp
    private Instant createdAt;
}
