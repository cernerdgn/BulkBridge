package com.bulkbridge.dataimport.enums;

public enum ImportStatus {

    PENDING,
    PROCESSING,
    COMPLETED,
    FAILED,
    PARTIALLY_COMPLETED;

    public static ImportStatus fromCounts(
            long successCount,
            long errorCount,
            long duplicateCount) {

        if (successCount < 0
                || errorCount < 0
                || duplicateCount < 0) {

            throw new IllegalArgumentException(
                    "Record counts cannot be negative"
            );
        }

        if (successCount == 0) {
            return FAILED;
        }

        if (errorCount > 0 || duplicateCount > 0) {
            return PARTIALLY_COMPLETED;
        }

        return COMPLETED;
    }

}