package com.album.last.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.ErrorResponse;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiResponse<Void>> handleResponseStatusException(ResponseStatusException exception) {
        if (exception.getStatusCode().is5xxServerError()) {
            log.error("HTTP server failure: status={}", exception.getStatusCode().value(), exception);
            return error(exception.getStatusCode().value(), "服务暂时不可用，请稍后重试");
        }
        String message = exception.getReason();
        return error(exception.getStatusCode().value(),
                message == null || message.isBlank() ? "操作失败" : message);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidationException(MethodArgumentNotValidException exception) {
        FieldError field = exception.getBindingResult().getFieldError();
        return error(400, field == null || field.getDefaultMessage() == null
                ? "参数校验失败" : field.getDefaultMessage());
    }

    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleRequestBodyException(
            org.springframework.http.converter.HttpMessageNotReadableException exception) {
        return error(400, "请求体格式错误");
    }

    @ExceptionHandler({org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
            org.springframework.web.bind.MissingServletRequestParameterException.class,
            org.springframework.web.bind.ServletRequestBindingException.class,
            org.springframework.web.method.annotation.HandlerMethodValidationException.class,
            jakarta.validation.ConstraintViolationException.class})
    public ResponseEntity<ApiResponse<Void>> handleParameterException(Exception exception) {
        return error(400, "参数缺失或格式错误，请检查编号和请求参数");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleException(Exception exception) {
        // Preserve Spring's protocol errors (405/406/413/415, etc.), without exposing internals.
        if (exception instanceof ErrorResponse response && response.getStatusCode().is4xxClientError()) {
            int status = response.getStatusCode().value();
            String message = switch (status) {
                case 404 -> "请求资源不存在";
                case 405 -> "请求方法不支持";
                case 413 -> "上传内容过大";
                case 415 -> "请求内容类型不支持";
                default -> "请求不符合接口要求";
            };
            return ResponseEntity.status(status).headers(response.getHeaders())
                    .body(ApiResponse.error(status, message));
        }
        // Do not log request bodies, credentials or authorization headers.
        log.error("Unhandled server exception", exception);
        return error(500, "系统繁忙，请稍后重试");
    }

    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleIntegrity(org.springframework.dao.DataIntegrityViolationException exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof org.hibernate.exception.ConstraintViolationException violation) {
                String name = violation.getConstraintName();
                if (name != null && name.toLowerCase(java.util.Locale.ROOT).contains("uk_user_username"))
                    return error(409, "账号已存在，请更换账号");
            }
        }
        log.error("Unexpected database integrity violation", exception);
        return error(500, "系统繁忙，请稍后重试");
    }

    private ResponseEntity<ApiResponse<Void>> error(int status, String message) {
        return ResponseEntity.status(status).body(ApiResponse.error(status, message));
    }
}
