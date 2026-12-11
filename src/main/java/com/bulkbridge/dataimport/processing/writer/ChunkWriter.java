package com.bulkbridge.dataimport.processing.writer;

import com.bulkbridge.common.message.MessageCode;
import com.bulkbridge.config.ImportProperties;
import com.bulkbridge.customer.model.CustomerCsvRecord;
import com.bulkbridge.customer.validation.CustomerValidator;
import com.bulkbridge.customer.validation.ValidationError;
import com.bulkbridge.dataimport.entity.ImportError;
import com.bulkbridge.dataimport.enums.ImportErrorType;
import com.bulkbridge.dataimport.enums.ImportStatus;
import com.bulkbridge.dataimport.processing.reader.CsvReader.CsvRow;
import com.bulkbridge.dataimport.repository.ImportErrorRepository;
import com.bulkbridge.dataimport.repository.ImportJobRepository;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ChunkWriter {
    private final JdbcTemplate jdbc;
    private final ImportJobRepository jobs;
    private final ImportErrorRepository errors;
    private final CustomerValidator validator;
    private final ImportProperties properties;

    public ChunkWriter(
            JdbcTemplate jdbc,
            ImportJobRepository jobs,
            ImportErrorRepository errors,
            CustomerValidator validator,
            ImportProperties properties) {
        this.jdbc = jdbc;
        this.jobs = jobs;
        this.errors = errors;
        this.validator = validator;
        this.properties = properties;
    }

    @Transactional
    public void write(UUID jobId, List<CsvRow> rows) {
        if (rows.isEmpty() || rows.size() > properties.getChunkSize()) {
            throw new IllegalArgumentException("Invalid chunk size");
        }
        var job = jobs.findLockedById(jobId).orElseThrow();
        if (job.getStatus() != ImportStatus.PROCESSING) {
            throw new IllegalStateException("Job is not processing");
        }
        List<CustomerCsvRecord> valid = new ArrayList<>();
        List<ImportError> failures = new ArrayList<>();
        for (CsvRow row : rows) {
            if (!row.isValid()) {
                failures.add(
                        failure(
                                jobId,
                                row.rowNumber(),
                                ImportErrorType.PARSE,
                                List.of(row.error())));
                continue;
            }
            var result = validator.validate(row.customer());
            if (result.isValid()) valid.add(row.customer());
            else
                failures.add(
                        failure(
                                jobId,
                                row.rowNumber(),
                                ImportErrorType.VALIDATION,
                                result.errors()));
        }
        long invalidCount = failures.size();
        Map<String, String> inserted = insert(jobId, valid);
        long successCount = inserted.size();
        // RETURNING identifies actual inserts, including conflicts on either unique key.
        for (CustomerCsvRecord row : valid) {
            if (Objects.equals(inserted.get(row.customerId()), row.nationalId())) {
                inserted.remove(row.customerId());
            } else {
                failures.add(
                        new ImportError(
                                jobId,
                                row.rowNumber(),
                                ImportErrorType.DUPLICATE,
                                MessageCode.DUPLICATE_CUSTOMER.getCode(),
                                MessageCode.DUPLICATE_CUSTOMER.getDefaultMessage()));
            }
        }
        errors.saveAll(failures);
        job.addChunkCounts(successCount, invalidCount, valid.size() - successCount);
        // Flush errors and counters before returning; any failure rolls back JDBC inserts too.
        jobs.flush();
    }

    private Map<String, String> insert(UUID jobId, List<CustomerCsvRecord> records) {
        if (records.isEmpty()) return new HashMap<>();
        String values =
                String.join(
                        ",",
                        Collections.nCopies(
                                records.size(), "(?,?,?,?,?,?,?::date,?::date,?::uuid,?)"));
        String sql =
                """
                INSERT INTO customers (customer_id, first_name, last_name, national_id, email,
                    phone, birth_date, created_date, import_job_id)
                SELECT customer_id, first_name, last_name, national_id, email, phone, birth_date,
                    created_date, import_job_id
                FROM (VALUES %s) AS input(customer_id, first_name, last_name, national_id,
                    email, phone, birth_date, created_date, import_job_id, row_number)
                ORDER BY customer_id, national_id, row_number
                ON CONFLICT DO NOTHING RETURNING customer_id, national_id
                """
                        .formatted(values);
        return jdbc.query(
                sql,
                statement -> {
                    int index = 1;
                    for (CustomerCsvRecord row : records) {
                        statement.setString(index++, row.customerId());
                        statement.setString(index++, row.firstName());
                        statement.setString(index++, row.lastName());
                        statement.setString(index++, row.nationalId());
                        statement.setString(index++, row.email());
                        statement.setString(index++, row.phone());
                        statement.setDate(index++, Date.valueOf(LocalDate.parse(row.birthDate())));
                        statement.setDate(
                                index++, Date.valueOf(LocalDate.parse(row.createdDate())));
                        statement.setObject(index++, jobId);
                        statement.setLong(index++, row.rowNumber());
                    }
                },
                result -> {
                    Map<String, String> inserted = new HashMap<>();
                    while (result.next()) inserted.put(result.getString(1), result.getString(2));
                    return inserted;
                });
    }

    private ImportError failure(
            UUID jobId, long row, ImportErrorType type, List<ValidationError> violations) {
        String codes =
                violations.stream()
                        .map(ValidationError::code)
                        .distinct()
                        .collect(Collectors.joining(","));
        String messages =
                violations.stream()
                        .map(error -> error.field() + ": " + error.message())
                        .collect(Collectors.joining("; "));
        // Store one error record per invalid input record, regardless of violation count.
        return new ImportError(
                jobId,
                row,
                type,
                codes.length() <= 32 ? codes : violations.getFirst().code(),
                messages);
    }
}
