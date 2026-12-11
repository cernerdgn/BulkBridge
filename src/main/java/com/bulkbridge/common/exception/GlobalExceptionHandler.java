package com.bulkbridge.common.exception;

import com.bulkbridge.common.message.MessageCode;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ApiError> api(ApiException error) {
        var response = ResponseEntity.status(error.status);
        if (error.status.value() == 503) response.header("Retry-After", "10");
        return response.body(
                new ApiError(error.code.getCode(), error.code.getDefaultMessage(), error.jobId));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ApiError> tooLarge() {
        return ResponseEntity.status(413)
                .body(
                        new ApiError(
                                MessageCode.FILE_SIZE_EXCEEDED.getCode(),
                                MessageCode.FILE_SIZE_EXCEEDED.getDefaultMessage(),
                                null));
    }

    @ExceptionHandler({
        MethodArgumentTypeMismatchException.class,
        ServletRequestBindingException.class,
        IllegalArgumentException.class,
        MultipartException.class,
        MissingServletRequestPartException.class
    })
    ResponseEntity<ApiError> invalidRequest() {
        return ResponseEntity.badRequest()
                .body(new ApiError("BAD_REQUEST", "Invalid request parameters or file", null));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ApiError> unsupportedMedia() {
        return ResponseEntity.status(415)
                .body(new ApiError("UNSUPPORTED_MEDIA_TYPE", "Use multipart/form-data", null));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ApiError> unsupportedMethod() {
        return ResponseEntity.status(405)
                .body(new ApiError("METHOD_NOT_ALLOWED", "HTTP method is not supported", null));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ApiError> notFound() {
        return ResponseEntity.status(404)
                .body(new ApiError("NOT_FOUND", "Resource not found", null));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> unexpected(Exception error) {
        log.error("Request failed category={}", error.getClass().getSimpleName());
        return ResponseEntity.internalServerError()
                .body(
                        new ApiError(
                                MessageCode.INTERNAL_ERROR.getCode(),
                                MessageCode.INTERNAL_ERROR.getDefaultMessage(),
                                null));
    }

    public record ApiError(String code, String message, UUID jobId) {}
}
