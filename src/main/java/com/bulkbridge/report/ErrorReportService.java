package com.bulkbridge.report;

import com.bulkbridge.dataimport.repository.ImportErrorRepository;
import java.io.IOException;
import java.io.Writer;
import java.util.UUID;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

@Service
public class ErrorReportService {
    private final ImportErrorRepository errors;

    public ErrorReportService(ImportErrorRepository errors) {
        this.errors = errors;
    }

    public void export(UUID jobId, Writer output) throws IOException {
        try (CSVPrinter printer =
                new CSVPrinter(
                        output,
                        CSVFormat.RFC4180
                                .builder()
                                .setHeader(
                                        "Row Number", "Error Type", "Error Code", "Error Message")
                                .get())) {
            long lastId = 0;
            while (true) {
                var page =
                        errors.findByImportJobIdAndIdGreaterThanOrderByIdAsc(
                                jobId, lastId, PageRequest.of(0, 1000));
                for (var error : page) {
                    printer.printRecord(
                            error.getRowNumber(),
                            error.getErrorType(),
                            safeCell(error.getErrorCode()),
                            safeCell(error.getErrorMessage()));
                    lastId = error.getId();
                }
                printer.flush();
                if (!page.hasNext()) break;
            }
        }
    }

    static String safeCell(String value) {
        if (value == null || value.isEmpty()) return "";
        String stripped = value.stripLeading();
        if (!stripped.isEmpty() && "=+-@".indexOf(stripped.charAt(0)) >= 0
                || value.charAt(0) == '\t'
                || value.charAt(0) == '\r'
                || value.charAt(0) == '\n') return "'" + value;
        return value;
    }
}
