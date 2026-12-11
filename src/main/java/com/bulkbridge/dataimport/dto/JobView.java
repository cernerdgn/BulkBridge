package com.bulkbridge.dataimport.dto;

import com.bulkbridge.dataimport.entity.ImportJob;
import com.bulkbridge.dataimport.enums.ImportStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

public record JobView(
        UUID id,
        String fileName,
        long fileSize,
        ImportStatus status,
        Long totalCount,
        long processedCount,
        long successCount,
        long errorCount,
        long duplicateCount,
        Double progressPercent,
        Instant createdAt,
        Instant startedAt,
        Instant completedAt,
        String failureReason,
        Double durationSeconds) {
    public static JobView from(ImportJob job) {
        Double progress =
                job.getTotalCount() == null
                        ? null
                        : job.getTotalCount() == 0
                                ? 100.0
                                : 100.0 * job.getProcessedCount() / job.getTotalCount();
        Double duration =
                job.getStartedAt() == null
                        ? null
                        : Duration.between(
                                                job.getStartedAt(),
                                                job.getCompletedAt() == null
                                                        ? Instant.now()
                                                        : job.getCompletedAt())
                                        .toMillis()
                                / 1000.0;
        return new JobView(
                job.getId(),
                job.getOriginalFileName(),
                job.getFileSize(),
                job.getStatus(),
                job.getTotalCount(),
                job.getProcessedCount(),
                job.getSuccessCount(),
                job.getErrorCount(),
                job.getDuplicateCount(),
                progress,
                job.getCreatedAt(),
                job.getStartedAt(),
                job.getCompletedAt(),
                job.getFailureReason(),
                duration);
    }
}
