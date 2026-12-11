package com.bulkbridge.dataimport.processing.runner;

import com.bulkbridge.config.ImportProperties;
import com.bulkbridge.dataimport.processing.reader.CsvReader;
import com.bulkbridge.dataimport.processing.writer.ChunkWriter;
import com.bulkbridge.dataimport.service.JobLifecycle;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class ImportRunner {
    private static final Logger log = LoggerFactory.getLogger(ImportRunner.class);
    private final ImportProperties properties;
    private final ChunkWriter writer;
    private final JobLifecycle lifecycle;

    public ImportRunner(ImportProperties properties, ChunkWriter writer, JobLifecycle lifecycle) {
        this.properties = properties;
        this.writer = writer;
        this.lifecycle = lifecycle;
    }

    public void run(UUID jobId, Path path) {
        try {
            if (!lifecycle.claim(jobId)) return;
            log.info("Import started jobId={}", jobId);
            long processed = 0;
            try (CsvReader reader = new CsvReader(path, properties.getMaxRecordChars())) {
                var chunk = new ArrayList<CsvReader.CsvRow>(properties.getChunkSize());
                CsvReader.CsvRow row;
                while ((row = reader.readNext()) != null) {
                    if (Thread.currentThread().isInterrupted())
                        throw new IOException("Import interrupted");
                    if (++processed > properties.getMaxRecords())
                        throw new IOException("Record limit exceeded");
                    chunk.add(row);
                    if (chunk.size() == properties.getChunkSize()) {
                        writer.write(jobId, chunk);
                        chunk.clear();
                        log.debug("Chunk committed jobId={} processed={}", jobId, processed);
                    }
                }
                if (!chunk.isEmpty()) writer.write(jobId, chunk);
            }
            lifecycle.complete(jobId);
            log.info("Import finished jobId={} processed={}", jobId, processed);
        } catch (Exception exception) {
            // Database/parser exceptions may contain row values. Never log their message or stack
            // trace.
            log.error(
                    "Import failed jobId={} category={}",
                    jobId,
                    exception.getClass().getSimpleName());
            try {
                lifecycle.fail(
                        jobId,
                        exception instanceof IOException
                                ? "CSV could not be read or an input limit was exceeded"
                                : "Import processing failed; committed chunks are preserved");
            } catch (Exception updateFailure) {
                log.error(
                        "Could not persist failure jobId={} category={}",
                        jobId,
                        updateFailure.getClass().getSimpleName());
            }
        }
    }
}
