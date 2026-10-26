package com.educycle.infrastructure.web;

import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** 全局异常处理（01 §3）：统一转换为 {code, message, traceId}。 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler({MethodArgumentNotValidException.class, ConstraintViolationException.class,
            MaxUploadSizeExceededException.class})
    public ResponseEntity<ApiError> validation(Exception ex) {
        String message = "参数校验失败";
        if (ex instanceof MethodArgumentNotValidException e && e.getBindingResult().getFieldErrors().isEmpty() == false) {
            FieldError fe = e.getBindingResult().getFieldErrors().get(0);
            message = fe.getField() + "：" + fe.getDefaultMessage();
        } else if (ex instanceof ConstraintViolationException e && !e.getConstraintViolations().isEmpty()) {
            message = e.getConstraintViolations().iterator().next().getMessage();
        } else if (ex instanceof MaxUploadSizeExceededException) {
            message = "上传文件超过大小限制";
        }
        return build(ErrorCode.VALIDATION_ERROR, message);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class})
    public ResponseEntity<ApiError> badRequest(Exception ex) {
        return build(ErrorCode.VALIDATION_ERROR, "请求参数格式错误");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiError> methodNotSupported(HttpRequestMethodNotSupportedException ex) {
        return build(ErrorCode.VALIDATION_ERROR, "请求方法不支持");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiError> mediaTypeNotSupported(HttpMediaTypeNotSupportedException ex) {
        return build(ErrorCode.VALIDATION_ERROR, "Content-Type 不支持");
    }

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiError> biz(BizException ex) {
        ApiError body = new ApiError(ex.errorCode().name(), ex.getMessage(), MDC.get(TraceIdFilter.MDC_KEY), ex.details());
        var builder = ResponseEntity.status(ex.errorCode().httpStatus());
        if (ex.errorCode() == ErrorCode.RATE_LIMITED) {
            builder = builder.header("Retry-After", "60");
        }
        return builder.body(body);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> forbidden(AccessDeniedException ex) {
        return build(ErrorCode.FORBIDDEN, "无权限执行该操作");
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiError> notFound(NoResourceFoundException ex) {
        return build(ErrorCode.NOT_FOUND, "资源不存在");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> integrity(DataIntegrityViolationException ex) {
        log.warn("数据完整性冲突 traceId={}: {}", MDC.get(TraceIdFilter.MDC_KEY), ex.getMostSpecificCause().getMessage());
        return build(ErrorCode.CONFLICT, "数据冲突，请刷新后重试");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> internal(Exception ex) {
        log.error("未处理异常 traceId={}", MDC.get(TraceIdFilter.MDC_KEY), ex);
        return build(ErrorCode.INTERNAL_ERROR, "服务异常，请稍后重试");
    }

    private ResponseEntity<ApiError> build(ErrorCode code, String message) {
        ApiError body = new ApiError(code.name(), message, MDC.get(TraceIdFilter.MDC_KEY), null);
        return ResponseEntity.status(code.httpStatus()).body(body);
    }
}
