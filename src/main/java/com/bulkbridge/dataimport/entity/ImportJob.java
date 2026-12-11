package com.bulkbridge.dataimport.entity;

import com.bulkbridge.dataimport.enums.ImportStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "import_jobs")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ImportJob {

    @Id private UUID id;

    @Column(name = "original_file_name", nullable = false, length = 255)
    private String originalFileName;

    @Column(name = "storage_path", nullable = false, length = 1024)
    private String storagePath;

    @Column(name = "file_size", nullable = false)
    private long fileSize;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ImportStatus status;

    @Column(name = "total_count")
    private Long totalCount;

    @Column(name = "processed_count", nullable = false)
    private long processedCount;

    @Column(name = "success_count", nullable = false)
    private long successCount;

    @Column(name = "error_count", nullable = false)
    private long errorCount;

    @Column(name = "duplicate_count", nullable = false)
    private long duplicateCount;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "failure_reason", length = 1000)
    private String failureReason;

    public ImportJob(String originalFileName, String storagePath, long fileSize) {
        if (fileSize < 0) {
            throw new IllegalArgumentException("File size cannot be negative");
        }
        this.id = UUID.randomUUID();
        this.originalFileName = originalFileName;
        this.storagePath = storagePath;
        this.fileSize = fileSize;
        this.status = ImportStatus.PENDING;
        this.createdAt = Instant.now();
    }

    /** Call inside the same transaction that writes this chunk's customers and errors. */
    public void addChunkCounts(long successes, long errors, long duplicates) {
        if (successes < 0 || errors < 0 || duplicates < 0) {
            throw new IllegalArgumentException("Chunk counts cannot be negative");
        }

        // Calculate first so an overflow cannot leave the entity partially modified.
        long nextSuccess = Math.addExact(successCount, successes);
        long nextError = Math.addExact(errorCount, errors);
        long nextDuplicate = Math.addExact(duplicateCount, duplicates);
        long nextProcessed = Math.addExact(Math.addExact(nextSuccess, nextError), nextDuplicate);
        if (totalCount != null && nextProcessed > totalCount) {
            throw new IllegalArgumentException("Processed count cannot exceed total count");
        }

        successCount = nextSuccess;
        errorCount = nextError;
        duplicateCount = nextDuplicate;
        processedCount = nextProcessed;
    }

    public void complete() {
        totalCount = processedCount;
        status = ImportStatus.fromCounts(successCount, errorCount, duplicateCount);
        completedAt = Instant.now();
    }

    public void fail(String reason) {
        status = ImportStatus.FAILED;
        failureReason = reason;
        completedAt = Instant.now();
    }
}
