package com.bulkbridge.dataimport.service;

import com.bulkbridge.common.exception.ApiException;
import com.bulkbridge.common.message.MessageCode;
import com.bulkbridge.dataimport.entity.ImportJob;
import com.bulkbridge.dataimport.enums.ImportStatus;
import com.bulkbridge.dataimport.repository.ImportJobRepository;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class JobLifecycle {
    private final ImportJobRepository jobs;

    public JobLifecycle(ImportJobRepository jobs) {
        this.jobs = jobs;
    }

    @Transactional
    public boolean claim(UUID id) {
        return jobs.claim(id, Instant.now()) == 1;
    }

    @Transactional
    public void complete(UUID id) {
        ImportJob job = jobs.findLockedById(id).orElseThrow();
        if (job.getStatus() == ImportStatus.PROCESSING) job.complete();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void fail(UUID id, String reason) {
        jobs.findLockedById(id)
                .ifPresent(
                        job -> {
                            if (job.getStatus() == ImportStatus.PENDING
                                    || job.getStatus() == ImportStatus.PROCESSING) job.fail(reason);
                        });
    }

    public ImportJob get(UUID id) {
        return jobs.findById(id)
                .orElseThrow(
                        () -> new ApiException(HttpStatus.NOT_FOUND, MessageCode.JOB_NOT_FOUND));
    }
}
