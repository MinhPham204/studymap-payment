package com.techmap.payment.presentation.exception;

import com.techmap.payment.application.common.ApiResponse;
import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.infrastructure.subscription.persistence.PlanCatalogVersionStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    @ExceptionHandler(AppException.class)
    public ResponseEntity<ApiResponse<Void>> handleAppException(AppException ex) {
        ErrorCode errorCode = ex.getErrorCode();
        return ResponseEntity.status(errorCode.getStatusCode())
                .body(ApiResponse.error(errorCode.getCode(),
                        ex.getMessage() == null ? errorCode.getMessage() : ex.getMessage()));
    }

    @ExceptionHandler(PlanCatalogVersionStore.CatalogVersionConflictException.class)
    public ResponseEntity<ApiResponse<Long>> handleCatalogConflict(
            PlanCatalogVersionStore.CatalogVersionConflictException ex) {
        return ResponseEntity.status(ErrorCode.CATALOG_VERSION_CONFLICT.getStatusCode())
                .body(ApiResponse.<Long>builder().code(ErrorCode.CATALOG_VERSION_CONFLICT.getCode())
                        .message(ErrorCode.CATALOG_VERSION_CONFLICT.getMessage())
                        .data(ex.getCurrentSequence()).build());
    }

    @ExceptionHandler(PlanCatalogVersionStore.CatalogValidationException.class)
    public ResponseEntity<ApiResponse<Void>> handleInvalidCatalog(
            PlanCatalogVersionStore.CatalogValidationException ex) {
        return ResponseEntity.status(ErrorCode.CATALOG_INVALID.getStatusCode())
                .body(ApiResponse.error(ErrorCode.CATALOG_INVALID.getCode(), ex.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .toList()
                .toString();
        if (message.isBlank()) {
            message = ErrorCode.METHOD_ARGUMENT_NOT_VALID.getMessage();
        }
        return ResponseEntity.badRequest()
                .body(ApiResponse.error(ErrorCode.METHOD_ARGUMENT_NOT_VALID.getCode(), message));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleGeneric(Exception ex) {
        log.error("Uncategorized exception", ex);
        return ResponseEntity.internalServerError()
                .body(ApiResponse.error(
                        ErrorCode.UNCATEGORIZED_EXCEPTION.getCode(),
                        ErrorCode.UNCATEGORIZED_EXCEPTION.getMessage()));
    }
}
