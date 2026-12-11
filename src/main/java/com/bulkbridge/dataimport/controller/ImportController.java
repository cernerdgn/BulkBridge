package com.bulkbridge.dataimport.controller;

import com.bulkbridge.common.exception.ApiException;
import com.bulkbridge.common.message.MessageCode;
import com.bulkbridge.dataimport.dto.*;
import com.bulkbridge.dataimport.enums.ImportStatus;
import com.bulkbridge.dataimport.repository.ImportErrorRepository;
import com.bulkbridge.dataimport.repository.ImportJobRepository;
import com.bulkbridge.dataimport.service.ImportService;
import com.bulkbridge.dataimport.service.JobLifecycle;
import com.bulkbridge.report.ErrorReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/imports")
@SecurityRequirement(name = "basicAuth")
public class ImportController {
    private final ImportService service;
    private final JobLifecycle lifecycle;
    private final ImportJobRepository jobs;
    private final ImportErrorRepository errors;
    private final ErrorReportService report;

    public ImportController(
            ImportService service,
            JobLifecycle lifecycle,
            ImportJobRepository jobs,
            ImportErrorRepository errors,
            ErrorReportService report) {
        this.service = service;
        this.lifecycle = lifecycle;
        this.jobs = jobs;
        this.errors = errors;
        this.report = report;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(
            summary = "Upload a UTF-8 CSV file",
            description =
                    "Requires X-Requested-With: BulkBridge. Returns 202 after job commit; 503 if worker queue is full.")
    public ResponseEntity<JobView> upload(
            @RequestPart("file") MultipartFile file,
            @RequestHeader("X-Requested-With") String requestedWith)
            throws IOException {
        // Cross-origin HTML forms cannot supply this header; CORS is not enabled.
        if (!"BulkBridge".equals(requestedWith))
            throw new IllegalArgumentException("Invalid upload header");
        var job = service.submit(file);
        return ResponseEntity.accepted()
                .location(URI.create("/api/v1/imports/" + job.getId()))
                .body(JobView.from(job));
    }

    @GetMapping
    @Operation(summary = "List import history, newest first")
    public PageView<JobView> history(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        validatePage(page, size);
        return PageView.from(
                jobs.findAll(
                                PageRequest.of(
                                        page,
                                        size,
                                        Sort.by(Sort.Direction.DESC, "createdAt", "id")))
                        .map(JobView::from));
    }

    @GetMapping("/{jobId}")
    @Operation(
            summary = "Job status and committed progress",
            description =
                    "totalCount and progressPercent are null until EOF. processedCount is updated after every committed chunk.")
    public JobView detail(@PathVariable UUID jobId) {
        return JobView.from(lifecycle.get(jobId));
    }

    @GetMapping("/{jobId}/summary")
    @Operation(summary = "Job result summary and processing duration")
    public JobView summary(@PathVariable UUID jobId) {
        return detail(jobId);
    }

    @GetMapping("/{jobId}/errors")
    @Operation(summary = "List validation, parse and duplicate errors")
    public PageView<ErrorView> errors(
            @PathVariable UUID jobId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        validatePage(page, size);
        lifecycle.get(jobId);
        return PageView.from(
                errors.findByImportJobId(jobId, PageRequest.of(page, size, Sort.by("id")))
                        .map(ErrorView::from));
    }

    @GetMapping(value = "/{jobId}/errors/export", produces = "text/csv")
    @Operation(
            summary = "Stream a terminal job's error report",
            description =
                    "Returns 409 while the job is pending/processing; reads errors in bounded pages.")
    public void export(@PathVariable UUID jobId, HttpServletResponse response) throws IOException {
        var job = lifecycle.get(jobId);
        if (job.getStatus() == ImportStatus.PENDING || job.getStatus() == ImportStatus.PROCESSING) {
            throw new ApiException(HttpStatus.CONFLICT, MessageCode.JOB_NOT_READY, jobId);
        }
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader(
                "Content-Disposition", "attachment; filename=\"errors-" + jobId + ".csv\"");
        response.setHeader("Cache-Control", "no-store");
        report.export(jobId, response.getWriter());
    }

    private void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100)
            throw new IllegalArgumentException("Invalid page bounds");
    }
}
