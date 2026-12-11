package com.bulkbridge;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class BulkBridgeApplicationIT {

    @Autowired JdbcTemplate jdbc;

    @Autowired PlatformTransactionManager transactionManager;

    private static final String INSERT_CUSTOMER =
            """
            INSERT INTO customers (customer_id, first_name, last_name, national_id,
                email, birth_date, created_date, import_job_id)
            VALUES (?, 'Synthetic', 'Customer', ?, 'test@example.com',
                DATE '2000-01-01', DATE '2026-01-01', ?)
            """;

    @Test
    void contextLoads() {
        assertEquals(
                1,
                jdbc.queryForObject(
                        "SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND success",
                        Integer.class));
        assertEquals(
                3,
                jdbc.queryForObject(
                        """
                SELECT count(*) FROM information_schema.tables
                WHERE table_schema = 'public'
                AND table_name IN ('customers', 'import_jobs', 'import_errors')
                """,
                        Integer.class));
    }

    @Test
    @Transactional
    void rejectsDuplicateCustomerId() {
        UUID job = insertJob();
        jdbc.update(INSERT_CUSTOMER, "C001", "10000000146", job);
        assertThrows(
                DuplicateKeyException.class,
                () -> jdbc.update(INSERT_CUSTOMER, "C001", "10000000214", job));
    }

    @Test
    @Transactional
    void rejectsDuplicateNationalId() {
        UUID job = insertJob();
        jdbc.update(INSERT_CUSTOMER, "C001", "10000000146", job);
        assertThrows(
                DuplicateKeyException.class,
                () -> jdbc.update(INSERT_CUSTOMER, "C002", "10000000146", job));
    }

    @Test
    @Transactional
    void returningCountsOnlyActuallyInsertedCustomers() {
        UUID job = insertJob();
        String sql = INSERT_CUSTOMER + " ON CONFLICT DO NOTHING RETURNING customer_id";
        assertEquals(1, jdbc.queryForList(sql, String.class, "C001", "10000000146", job).size());
        assertEquals(0, jdbc.queryForList(sql, String.class, "C001", "10000000214", job).size());
        assertEquals(0, jdbc.queryForList(sql, String.class, "C002", "10000000146", job).size());
        assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM customers", Long.class));
    }

    @Test
    @Transactional
    void rejectsInconsistentCounters() {
        UUID job = insertJob();
        assertThrows(
                DataIntegrityViolationException.class,
                () ->
                        jdbc.update(
                                "UPDATE import_jobs SET processed_count = 10, success_count = 9 WHERE id = ?",
                                job));
    }

    @Test
    @Transactional
    void rejectsNegativeCountersEvenWhenTheirSumMatches() {
        UUID job = insertJob();
        assertThrows(
                DataIntegrityViolationException.class,
                () ->
                        jdbc.update(
                                "UPDATE import_jobs SET success_count = -1, error_count = 1 WHERE id = ?",
                                job));
    }

    @Test
    @Transactional
    void rejectsProcessedCountAboveKnownTotal() {
        UUID job = insertJob();
        assertThrows(
                DataIntegrityViolationException.class,
                () ->
                        jdbc.update(
                                """
                UPDATE import_jobs SET total_count = 5, processed_count = 6, success_count = 6
                WHERE id = ?
                """,
                                job));
    }

    @Test
    @Transactional
    void rejectsErrorWithoutExistingJob() {
        assertThrows(
                DataIntegrityViolationException.class,
                () ->
                        jdbc.update(
                                """
                INSERT INTO import_errors (import_job_id, row_number, error_type, error_code, error_message)
                VALUES (?, 2, 'VALIDATION', 'VAL1001', 'Required field is missing')
                """,
                                UUID.randomUUID()));
    }

    @Test
    void rollsBackCustomerErrorAndCounterChangesTogether() {
        UUID job = insertJob();
        try {
            TransactionTemplate transaction = new TransactionTemplate(transactionManager);
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            transaction.executeWithoutResult(
                                    status -> {
                                        jdbc.update(
                                                INSERT_CUSTOMER, "ROLLBACK", "10000000146", job);
                                        jdbc.update(
                                                """
                        INSERT INTO import_errors (import_job_id, row_number, error_type, error_code, error_message)
                        VALUES (?, 3, 'VALIDATION', 'VAL1001', 'Required field is missing')
                        """,
                                                job);
                                        jdbc.update(
                                                """
                        UPDATE import_jobs SET processed_count = 2, success_count = 1, error_count = 1
                        WHERE id = ?
                        """,
                                                job);
                                        throw new IllegalStateException("Simulated chunk failure");
                                    }));
            assertEquals(
                    0L,
                    jdbc.queryForObject(
                            "SELECT count(*) FROM customers WHERE import_job_id = ?",
                            Long.class,
                            job));
            assertEquals(
                    0L,
                    jdbc.queryForObject(
                            "SELECT count(*) FROM import_errors WHERE import_job_id = ?",
                            Long.class,
                            job));
            assertEquals(
                    0L,
                    jdbc.queryForObject(
                            "SELECT processed_count FROM import_jobs WHERE id = ?",
                            Long.class,
                            job));
        } finally {
            jdbc.update("DELETE FROM import_jobs WHERE id = ?", job);
        }
    }

    private UUID insertJob() {
        UUID job = UUID.randomUUID();
        jdbc.update(
                """
                INSERT INTO import_jobs (id, original_file_name, storage_path, file_size)
                VALUES (?, 'synthetic.csv', 'test/synthetic.csv', 100)
                """,
                job);
        return job;
    }
}
