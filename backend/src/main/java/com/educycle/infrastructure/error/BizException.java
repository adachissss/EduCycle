package com.educycle.infrastructure.error;

import java.util.Map;

/** 业务异常：携带错误码与提示信息（可选 details 结构化字段），由全局异常处理器统一转换为 HTTP 响应。 */
public class BizException extends RuntimeException {

    private final ErrorCode errorCode;
    private final Map<String, Object> details;

    public BizException(ErrorCode errorCode, String message) {
        this(errorCode, message, null);
    }

    public BizException(ErrorCode errorCode, String message, Map<String, Object> details) {
        super(message);
        this.errorCode = errorCode;
        this.details = details;
    }

    public BizException(ErrorCode errorCode) {
        this(errorCode, errorCode.name());
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    public Map<String, Object> details() {
        return details;
    }
}
