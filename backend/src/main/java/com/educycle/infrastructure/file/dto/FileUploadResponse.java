package com.educycle.infrastructure.file.dto;

import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

/** 上传响应：{fileId, mimeType, sizeBytes}。 */
public record FileUploadResponse(
        @JsonSerialize(using = ToStringSerializer.class) Long fileId,
        String mimeType,
        long sizeBytes) {
}
