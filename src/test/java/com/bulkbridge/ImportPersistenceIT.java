package com.bulkbridge;

import static org.junit.jupiter.api.Assertions.*;

import com.bulkbridge.common.message.MessageCode;
import com.bulkbridge.dataimport.entity.ImportError;
import com.bulkbridge.dataimport.entity.ImportJob;
import com.bulkbridge.dataimport.enums.ImportErrorType;
import com.bulkbridge.dataimport.enums.ImportStatus;
import com.bulkbridge.dataimport.repository.ImportErrorRepository;
import com.bulkbridge.dataimport.repository.ImportJobRepository;
import jakarta.persistence.EntityManager;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class ImportPersistenceIT {

    @Autowired ImportJobRepository jobs;

    @Autowired ImportErrorRepository errors;

    @Autowired JdbcTemplate jdbc;

    @Autowired EntityManager entityManager;

    @Autowired PlatformTransactionManager transactionManager;

    @Test
    @Transactional
    void persistsJobDefaultsAndReadsThemBackFromPostgres() {
        ImportJob saved = jobs.saveAndFlush(new ImportJob("sample.csv", "test/sample.csv", 123));
        UUID id = saved.getId();
        entityManager.clear();

        ImportJob loaded = jobs.findById(id).orElseThrow();
        assertEquals(4, loaded.getId().version());
        assertEquals("sample.csv", loaded.getOriginalFileName());
        assertEquals("test/sample.csv", loaded.getStoragePath());
        assertEquals(123, loaded.getFileSize());
        assertEquals(ImportStatus.PENDING, loaded.getStatus());
        assertEquals(0, loaded.getProcessedCount());
        assertEquals(0, loaded.getSuccessCount());
        assertEquals(0, loaded.getErrorCount());
        assertEquals(0, loaded.getDuplicateCount());
        assertNull(loaded.getTotalCount());
        assertNotNull(loaded.getCreatedAt());
        assertNull(loaded.getStartedAt());
        assertNull(loaded.getCompletedAt());
        assertNull(loaded.getFailureReason());
    }

    @Test
    @Transactional
    void pagesJobHistoryWithStableSort() {
        for (int i = 0; i < 3; i++) {
            jobs.save(new ImportJob("sample-" + i + ".csv", "test/" + i, 100));
        }
        jobs.flush();
        entityManager.clear();

        Sort sort = Sort.by(Sort.Direction.DESC, "createdAt", "id");
        Page<ImportJob> first = jobs.findAll(PageRequest.of(0, 2, sort));
        Page<ImportJob> second = jobs.findAll(PageRequest.of(1, 2, sort));

        assertEquals(3, first.getTotalElements());
        assertEquals(2, first.getNumberOfElements());
        assertEquals(1, second.getNumberOfElements());
        assertTrue(first.hasNext());
        assertFalse(second.hasNext());
        HashSet<UUID> ids = new HashSet<>();
        first.forEach(job -> ids.add(job.getId()));
        second.forEach(job -> ids.add(job.getId()));
        assertEquals(3, ids.size());
    }

    @Test
    @Transactional
    void pagesOnlyTheSelectedJobsErrors() {
        ImportJob job = jobs.saveAndFlush(new ImportJob("sample.csv", "test/sample.csv", 100));
        ImportJob otherJob = jobs.saveAndFlush(new ImportJob("other.csv", "test/other.csv", 100));
        errors.saveAllAndFlush(
                List.of(
                        error(job.getId(), 2),
                        error(job.getId(), 3),
                        error(job.getId(), 4),
                        error(otherJob.getId(), 2)));
        entityManager.clear();

        Page<ImportError> first =
                errors.findByImportJobId(job.getId(), PageRequest.of(0, 2, Sort.by("id")));
        Page<ImportError> second =
                errors.findByImportJobId(job.getId(), PageRequest.of(1, 2, Sort.by("id")));

        assertEquals(3, first.getTotalElements());
        assertEquals(List.of(2L, 3L), first.map(ImportError::getRowNumber).getContent());
        assertEquals(List.of(4L), second.map(ImportError::getRowNumber).getContent());
        ImportError loaded = first.getContent().getFirst();
        assertEquals(job.getId(), loaded.getImportJobId());
        assertEquals(ImportErrorType.VALIDATION, loaded.getErrorType());
        assertEquals(MessageCode.REQUIRED_FIELD.getCode(), loaded.getErrorCode());
        assertEquals(MessageCode.REQUIRED_FIELD.getDefaultMessage(), loaded.getErrorMessage());
        assertNotNull(loaded.getCreatedAt());
    }

    @Test
    void commitsJpaErrorsAndCountersWithJdbcCustomers() {
        ImportJob job = jobs.saveAndFlush(new ImportJob("commit.csv", "test/commit.csv", 100));
        try {
            new TransactionTemplate(transactionManager)
                    .executeWithoutResult(
                            status -> {
                                writeChunk(job.getId());
                                entityManager.flush();
                            });

            assertEquals(1L, countRows("customers", job.getId()));
            assertEquals(1L, countRows("import_errors", job.getId()));
            ImportJob loaded = jobs.findById(job.getId()).orElseThrow();
            assertEquals(2, loaded.getProcessedCount());
            assertEquals(1, loaded.getSuccessCount());
            assertEquals(1, loaded.getErrorCount());
            assertEquals(0, loaded.getDuplicateCount());
        } finally {
            deleteTestJob(job.getId());
        }
    }

    @Test
    void rollsBackJpaAndJdbcTogetherWhenPostgresRejectsAnUpdate() {
        ImportJob job = jobs.saveAndFlush(new ImportJob("rollback.csv", "test/rollback.csv", 100));
        try {
            assertThrows(
                    DataIntegrityViolationException.class,
                    () ->
                            new TransactionTemplate(transactionManager)
                                    .executeWithoutResult(
                                            status -> {
                                                writeChunk(job.getId());
                                                entityManager.flush();
                                                // A real database constraint failure after both JPA
                                                // and JDBC have written.
                                                jdbc.update(
                                                        "UPDATE import_jobs SET processed_count = 99 WHERE id = ?",
                                                        job.getId());
                                            }));

            assertEquals(0L, countRows("customers", job.getId()));
            assertEquals(0L, countRows("import_errors", job.getId()));
            ImportJob loaded = jobs.findById(job.getId()).orElseThrow();
            assertEquals(0, loaded.getProcessedCount());
            assertEquals(0, loaded.getSuccessCount());
            assertEquals(0, loaded.getErrorCount());
            assertEquals(0, loaded.getDuplicateCount());
        } finally {
            deleteTestJob(job.getId());
        }
    }

    private void writeChunk(UUID jobId) {
        ImportJob job = jobs.findById(jobId).orElseThrow();
        jdbc.update(
                """
                INSERT INTO customers (customer_id, first_name, last_name, national_id,
                    email, birth_date, created_date, import_job_id)
                VALUES ('SYNTHETIC', 'Synthetic', 'Customer', '10000000146',
                    'test@example.com', DATE '2000-01-01', DATE '2026-01-01', ?)
                """,
                jobId);
        errors.save(error(jobId, 3));
        job.addChunkCounts(1, 1, 0);
    }

    private ImportError error(UUID jobId, long rowNumber) {
        return new ImportError(
                jobId,
                rowNumber,
                ImportErrorType.VALIDATION,
                MessageCode.REQUIRED_FIELD.getCode(),
                MessageCode.REQUIRED_FIELD.getDefaultMessage());
    }

    private long countRows(String table, UUID jobId) {
        // Table names are fixed test constants, never API input.
        return jdbc.queryForObject(
                "SELECT count(*) FROM " + table + " WHERE import_job_id = ?", Long.class, jobId);
    }

    private void deleteTestJob(UUID jobId) {
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update("DELETE FROM import_errors WHERE import_job_id = ?", jobId);
                            jdbc.update("DELETE FROM customers WHERE import_job_id = ?", jobId);
                            jdbc.update("DELETE FROM import_jobs WHERE id = ?", jobId);
                        });
    }
}
