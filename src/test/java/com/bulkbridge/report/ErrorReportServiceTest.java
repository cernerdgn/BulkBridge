package com.bulkbridge.report;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ErrorReportServiceTest {
    @ParameterizedTest
    @ValueSource(
            strings = {
                "=SUM(1,2)",
                "+1",
                "-1",
                "@command",
                "  =SUM(1,2)",
                "\ttext",
                "\rtext",
                "\ntext"
            })
    void escapesSpreadsheetFormulas(String value) {
        assertEquals("'" + value, ErrorReportService.safeCell(value));
    }

    @Test
    void preservesPlainMessages() {
        assertEquals("Invalid email format", ErrorReportService.safeCell("Invalid email format"));
        assertEquals("", ErrorReportService.safeCell(null));
    }
}
