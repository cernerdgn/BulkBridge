package com.bulkbridge.dataimport.enums;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class ImportStatusTest {
    @ParameterizedTest
    @CsvSource({
            "100, 0, 0, COMPLETED",
            "90, 10, 0, PARTIALLY_COMPLETED",
            "90, 0, 10, PARTIALLY_COMPLETED",
            "80, 10, 10, PARTIALLY_COMPLETED",
            "0, 100, 0, FAILED",
            "0, 0, 100, FAILED",
            "0, 0, 0, FAILED"
    })

    void shouldCalculateFinalStatus(
            long successCount,
            long errorCount,
            long duplicateCount,
            ImportStatus expectedStatus) {
        ImportStatus actualStatus = ImportStatus.fromCounts(
                successCount,
                errorCount,
                duplicateCount
        );

        assertEquals(expectedStatus, actualStatus);
    }

    @ParameterizedTest
    @CsvSource({
            "-1, 0, 0",
            "0, -1, 0",
            "0, 0, -1"
    })
    void shouldRejectNegativeCounts(
            long successCount,
            long errorCount,
            long duplicateCount) {

        assertThrows(
                IllegalArgumentException.class,
                () -> ImportStatus.fromCounts(
                        successCount,
                        errorCount,
                        duplicateCount
                )
        );
    }
}
