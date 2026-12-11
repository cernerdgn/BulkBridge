package com.bulkbridge.dataimport.entity;

import com.bulkbridge.dataimport.enums.ImportErrorType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "import_errors")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ImportError {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Store just the job ID; the database foreign key enforces the relationship.
    @Column(name = "import_job_id", nullable = false)
    private UUID importJobId;

    @Column(name = "row_number", nullable = false)
    private long rowNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "error_type", nullable = false, length = 16)
    private ImportErrorType errorType;

    @Column(name = "error_code", nullable = false, length = 32)
    private String errorCode;

    @Column(name = "error_message", nullable = false, length = 2000)
    private String errorMessage;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** errorMessage must contain a fixed explanation, never raw customer data. */
    public ImportError(
            UUID importJobId,
            long rowNumber,
            ImportErrorType errorType,
            String errorCode,
            String errorMessage) {
        this.importJobId = importJobId;
        this.rowNumber = rowNumber;
        this.errorType = errorType;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
        this.createdAt = Instant.now();
    }
}
