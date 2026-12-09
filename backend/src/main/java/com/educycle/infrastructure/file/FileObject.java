package com.educycle.infrastructure.file;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** 文件元数据（不存二进制；storage_key 指向持久化目录）。 */
@Getter
@Setter
@TableName(value = "file_object", autoResultMap = true)
public class FileObject {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long uploaderId;

    /** 上传用途（FilePurpose.name()）：头像/证明等用途在绑定时校验，防止敏感材料用途混用。 */
    private String purpose;

    private String storageKey;

    private String mimeType;

    private Long sizeBytes;

    private String visibility = "PRIVATE";

    /** 过期时间：未绑定文件 7 天后清理；绑定后由业务保留策略决定 */
    private Instant retentionUntil;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;
}
