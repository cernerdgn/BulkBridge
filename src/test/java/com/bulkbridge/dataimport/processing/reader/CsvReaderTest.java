package com.bulkbridge.dataimport.processing.reader;

import static org.junit.jupiter.api.Assertions.*;

import com.bulkbridge.common.message.MessageCode;
import com.bulkbridge.customer.validation.CustomerValidator;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CsvReaderTest {

    private static final String HEADER =
            "Customer ID,First Name,Last Name,National ID,Email,Phone,Birth Date,Created Date\r\n";
    private static final String VALID_ROW =
            "C001,Test,Customer,10000000146,test@example.com,,2000-01-23,2026-12-08\r\n";

    @TempDir Path directory;

    @Test
    void readsCustomerCompatibleWithExistingValidator() throws IOException {
        try (CsvReader reader = open(HEADER + VALID_ROW)) {
            CsvReader.CsvRow row = reader.readNext();

            assertTrue(row.isValid());
            assertEquals(2, row.rowNumber());
            assertEquals(row.rowNumber(), row.customer().rowNumber());
            assertEquals("C001", row.customer().customerId());
            assertEquals("", row.customer().phone());
            assertTrue(new CustomerValidator().validate(row.customer()).isValid());
            assertNull(reader.readNext());
            assertNull(reader.readNext());
        }
    }

    @Test
    void acceptsUtf8BomAndTurkishCharacters() throws IOException {
        try (CsvReader reader = open("\uFEFF" + HEADER + VALID_ROW.replace("Test", "Çağrı"))) {
            assertEquals("Çağrı", reader.readNext().customer().firstName());
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "Wrong,First Name,Last Name,National ID,Email,Phone,Birth Date,Created Date\n",
                "Customer ID,First Name,Last Name,National ID,Email,Phone,Birth Date\n",
                "Customer ID,First Name,Last Name,National ID,Email,Phone,Birth Date,Created Date,Extra\n",
                "Customer ID,First Name,Last Name,National ID,Email,Phone,Birth Date,Birth Date\n",
                "First Name,Customer ID,Last Name,National ID,Email,Phone,Birth Date,Created Date\n"
            })
    void rejectsInvalidHeader(String header) {
        assertThrows(
                IOException.class,
                () -> {
                    try (CsvReader ignored = open(header)) {
                        fail("Invalid header must be rejected when the file is opened");
                    }
                });
    }

    @Test
    void headerOnlyFileHasNoDataRecords() throws IOException {
        try (CsvReader reader = open(HEADER)) {
            assertNull(reader.readNext());
        }
    }

    @Test
    void readsQuotedCommaEscapedQuoteAndMultilineField() throws IOException {
        String first =
                VALID_ROW.replace("Test,Customer", "\"Test, \"\"Example\"\"\",\"Multi\nLine\"");
        try (CsvReader reader = open(HEADER + first + VALID_ROW)) {
            CsvReader.CsvRow row = reader.readNext();
            assertEquals("Test, \"Example\"", row.customer().firstName());
            assertEquals("Multi\nLine", row.customer().lastName());
            assertEquals(2, row.rowNumber());
            assertEquals(3, reader.readNext().rowNumber());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"too,few\r\n", "1,2,3,4,5,6,7,8,9\r\n", "\r\n"})
    void reportsColumnCountErrorAndContinues(String invalidRow) throws IOException {
        try (CsvReader reader = open(HEADER + invalidRow + VALID_ROW)) {
            CsvReader.CsvRow invalid = reader.readNext();
            assertFalse(invalid.isValid());
            assertNull(invalid.customer());
            assertEquals(2, invalid.rowNumber());
            assertEquals(MessageCode.INVALID_FILE.getCode(), invalid.error().code());
            CsvReader.CsvRow valid = reader.readNext();
            assertTrue(valid.isValid());
            assertEquals(3, valid.rowNumber());
            assertNull(reader.readNext());
        }
    }

    @Test
    void leavesBusinessValidationToCustomerValidator() throws IOException {
        try (CsvReader reader =
                open(HEADER + VALID_ROW.replace("test@example.com", "invalid-email"))) {
            CsvReader.CsvRow row = reader.readNext();
            assertTrue(row.isValid());
            assertFalse(new CustomerValidator().validate(row.customer()).isValid());
        }
    }

    @Test
    void parsesLazilyAndFailsOnBrokenQuotingWithoutExposingData() throws IOException {
        try (CsvReader reader = open(HEADER + VALID_ROW + "\"private-customer-data")) {
            assertTrue(reader.readNext().isValid());
            IOException error = assertThrows(IOException.class, reader::readNext);
            assertFalse(error.getMessage().contains("private-customer-data"));
            assertNull(error.getCause());
        }
    }

    @Test
    void readsTenThousandRecordsSequentially() throws IOException {
        Path path = directory.resolve("synthetic.csv");
        try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            writer.write(HEADER);
            for (int i = 0; i < 10_000; i++) {
                writer.write(VALID_ROW);
            }
        }

        try (CsvReader reader = new CsvReader(path)) {
            int count = 0;
            CsvReader.CsvRow row;
            while ((row = reader.readNext()) != null) {
                assertTrue(row.isValid());
                assertEquals(++count + 1L, row.rowNumber());
            }
            assertEquals(10_000, count);
        }
    }

    private CsvReader open(String content) throws IOException {
        Path path = directory.resolve("customers.csv");
        Files.writeString(path, content, StandardCharsets.UTF_8);
        return new CsvReader(path);
    }

    @Test
    void rejectsOversizedQuotedRecordBeforeAllocatingTheWholeField() throws IOException {
        Path path = directory.resolve("oversized.csv");
        Files.writeString(path, HEADER + "\"" + "x\n".repeat(10_000) + "\",a,b,c,d,e,f,g\n");
        assertThrows(
                IOException.class,
                () -> {
                    try (CsvReader reader = new CsvReader(path, 1024)) {
                        while (reader.readNext() != null) {}
                    }
                });
    }

    @Test
    void rejectsNullBytesAndMalformedUtf8() throws IOException {
        assertThrows(
                IOException.class,
                () -> {
                    try (CsvReader reader =
                            open(HEADER + VALID_ROW.replace("Test", "Test\u0000"))) {
                        reader.readNext();
                    }
                });
        Path path = directory.resolve("encoding.csv");
        Files.write(path, new byte[] {(byte) 0xC3, (byte) 0x28});
        assertThrows(
                IOException.class,
                () -> {
                    try (CsvReader ignored = new CsvReader(path)) {}
                });
    }
}
