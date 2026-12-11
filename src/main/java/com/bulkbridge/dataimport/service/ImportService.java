package com.bulkbridge.dataimport.service;

import com.bulkbridge.common.exception.ApiException;
import com.bulkbridge.common.message.MessageCode;
import com.bulkbridge.dataimport.entity.ImportJob;
import com.bulkbridge.dataimport.processing.runner.ImportRunner;
import com.bulkbridge.dataimport.repository.ImportJobRepository;
import com.bulkbridge.storage.FileStorageService;
import java.io.IOException;
import java.nio.file.Files;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ImportService {
    private final FileStorageService storage;
    private final ImportJobRepository jobs;
    private final TransactionTemplate transaction;
    private final ThreadPoolTaskExecutor executor;
    private final ImportRunner runner;
    private final JobLifecycle lifecycle;

    public ImportService(
            FileStorageService storage,
            ImportJobRepository jobs,
            PlatformTransactionManager manager,
            @Qualifier("importExecutor") ThreadPoolTaskExecutor executor,
            ImportRunner runner,
            JobLifecycle lifecycle) {
        this.storage = storage;
        this.jobs = jobs;
        this.transaction = new TransactionTemplate(manager);
        this.executor = executor;
        this.runner = runner;
        this.lifecycle = lifecycle;
    }

    public ImportJob submit(MultipartFile file) throws IOException {
        var stored = storage.store(file);
        ImportJob job;
        try {
            job =
                    transaction.execute(
                            status ->
                                    jobs.saveAndFlush(
                                            new ImportJob(
                                                    stored.originalName(),
                                                    stored.path().toString(),
                                                    stored.size())));
        } catch (RuntimeException exception) {
            Files.deleteIfExists(stored.path());
            throw exception;
        }
        // execute returns only after commit. A worker can never observe an uncommitted job.
        try {
            executor.execute(() -> runner.run(job.getId(), stored.path()));
        } catch (TaskRejectedException exception) {
            lifecycle.fail(job.getId(), "Worker queue is full; submit the file again later");
            Files.deleteIfExists(stored.path());
            throw new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE, MessageCode.CAPACITY_EXCEEDED, job.getId());
        }
        return job;
    }
}
