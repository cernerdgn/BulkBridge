package com.bulkbridge.dataimport.dto;

import com.bulkbridge.dataimport.entity.ImportError;
import com.bulkbridge.dataimport.enums.ImportErrorType;
import java.time.Instant;

public record ErrorView(
        long id,
        long rowNumber,
        ImportErrorType type,
        String code,
        String message,
        Instant createdAt) {
    public static ErrorView from(ImportError error) {
        return new ErrorView(
                error.getId(),
                error.getRowNumber(),
                error.getErrorType(),
                error.getErrorCode(),
                error.getErrorMessage(),
                error.getCreatedAt());
    }
}
