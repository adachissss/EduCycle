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

/** 文件与业务对象的绑定（一个文件可绑定多个业务）。 */
@Getter
@Setter
@TableName(value = "file_attachment", autoResultMap = true)
public class FileAttachment {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long fileId;

    private String businessType;

    private Long businessId;

    private Integer sort = 0;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;
}
