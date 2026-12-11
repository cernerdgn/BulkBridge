package com.bulkbridge.dataimport.entity;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ImportJobTest {

    @Test
    void accumulatesChunkCountsWithoutMixingErrorAndDuplicateCounts() {
        ImportJob job = new ImportJob("sample.csv", "test/sample.csv", 100);
        job.addChunkCounts(800, 100, 100);
        job.addChunkCounts(50, 20, 30);

        assertEquals(1100, job.getProcessedCount());
        assertEquals(850, job.getSuccessCount());
        assertEquals(120, job.getErrorCount());
        assertEquals(130, job.getDuplicateCount());
        assertNull(job.getTotalCount());
    }

    @ParameterizedTest
    @CsvSource({"-1, 0, 0", "0, -1, 0", "0, 0, -1"})
    void rejectsNegativeChunkCountsWithoutChangingState(
            long successes, long errors, long duplicates) {
        ImportJob job = new ImportJob("sample.csv", "test/sample.csv", 100);
        job.addChunkCounts(8, 1, 1);

        assertThrows(
                IllegalArgumentException.class,
                () -> job.addChunkCounts(successes, errors, duplicates));
        assertEquals(10, job.getProcessedCount());
        assertEquals(8, job.getSuccessCount());
        assertEquals(1, job.getErrorCount());
        assertEquals(1, job.getDuplicateCount());
    }

    @Test
    void rejectsOverflowWithoutPartiallyUpdatingCounts() {
        ImportJob job = new ImportJob("sample.csv", "test/sample.csv", 100);
        job.addChunkCounts(Long.MAX_VALUE, 0, 0);

        assertThrows(ArithmeticException.class, () -> job.addChunkCounts(0, 1, 0));
        assertEquals(Long.MAX_VALUE, job.getProcessedCount());
        assertEquals(Long.MAX_VALUE, job.getSuccessCount());
        assertEquals(0, job.getErrorCount());
        assertEquals(0, job.getDuplicateCount());
    }
}
