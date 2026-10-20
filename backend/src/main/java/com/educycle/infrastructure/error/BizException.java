package com.educycle.infrastructure.error;

/** 业务异常：携带错误码与提示信息，由全局异常处理器统一转换为 HTTP 响应。 */
public class BizException extends RuntimeException {

    private final ErrorCode errorCode;

    public BizException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public BizException(ErrorCode errorCode) {
        this(errorCode, errorCode.name());
    }

    public ErrorCode errorCode() {
        return errorCode;
    }
}
