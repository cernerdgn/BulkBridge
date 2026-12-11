package com.bulkbridge.dataimport.processing.reader;

import com.bulkbridge.common.message.MessageCode;
import com.bulkbridge.customer.model.CustomerCsvRecord;
import com.bulkbridge.customer.validation.ValidationError;
import java.io.BufferedReader;
import java.io.FilterReader;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

/** One instance per file; the caller must close it with try-with-resources. */
public final class CsvReader implements AutoCloseable {

    public static final List<String> HEADERS =
            List.of(
                    "Customer ID",
                    "First Name",
                    "Last Name",
                    "National ID",
                    "Email",
                    "Phone",
                    "Birth Date",
                    "Created Date");

    private final CSVParser parser;
    private final Iterator<CSVRecord> records;

    public CsvReader(Path path) throws IOException {
        this(path, 16_384);
    }

    public CsvReader(Path path, int maxRecordChars) throws IOException {
        if (maxRecordChars < 1) throw new IllegalArgumentException("Record limit must be positive");
        BufferedReader source = Files.newBufferedReader(path, StandardCharsets.UTF_8);
        CSVParser openedParser = null;
        try {
            // A UTF-8 BOM is allowed only at the beginning of the file.
            source.mark(1);
            if (source.read() != '\uFEFF') {
                source.reset();
            }

            openedParser =
                    CSVFormat.RFC4180
                            .builder()
                            .setHeader()
                            .setSkipHeaderRecord(true)
                            .setIgnoreEmptyLines(false)
                            .get()
                            .parse(new RecordLimitReader(source, maxRecordChars));

            if (!HEADERS.equals(openedParser.getHeaderNames())) {
                throw new IOException("CSV header must match the expected eight columns in order");
            }
        } catch (IOException | IllegalArgumentException | UncheckedIOException exception) {
            // Parser messages can contain customer data; expose only a fixed message.
            try {
                if (openedParser != null) {
                    openedParser.close();
                } else {
                    source.close();
                }
            } catch (IOException ignored) {
                throw new IOException("CSV header is invalid and the input could not be closed");
            }
            throw new IOException("CSV header is invalid; expected the documented eight columns");
        }

        parser = openedParser;
        records = parser.iterator();
    }

    /** Returns null at EOF. Row numbers count logical CSV records, including the header. */
    public CsvRow readNext() throws IOException {
        CSVRecord record;
        try {
            if (!records.hasNext()) {
                return null;
            }
            record = records.next();
        } catch (UncheckedIOException exception) {
            // Broken quoting/encoding means subsequent record boundaries are unreliable.
            throw new IOException(
                    "CSV structure or encoding is invalid, or the input could not be read");
        }

        long rowNumber = record.getRecordNumber() + 1;
        if (record.size() != HEADERS.size()) {
            return new CsvRow(rowNumber, null, ValidationError.of("row", MessageCode.INVALID_FILE));
        }

        CustomerCsvRecord customer =
                new CustomerCsvRecord(
                        rowNumber,
                        record.get(0),
                        record.get(1),
                        record.get(2),
                        record.get(3),
                        record.get(4),
                        record.get(5),
                        record.get(6),
                        record.get(7));
        return new CsvRow(rowNumber, customer, null);
    }

    @Override
    public void close() throws IOException {
        parser.close();
    }

    /** A column-count error is recoverable; the next logical record can still be read. */
    public record CsvRow(long rowNumber, CustomerCsvRecord customer, ValidationError error) {
        public boolean isValid() {
            return error == null;
        }
    }

    /** Bound each logical CSV record before Commons CSV can allocate an oversized field. */
    private static final class RecordLimitReader extends FilterReader {
        private final int limit;
        private int count;
        private boolean quoted;
        private boolean afterQuote;
        private boolean fieldStart = true;

        RecordLimitReader(Reader source, int limit) {
            super(source);
            this.limit = limit;
        }

        private void accept(int character) throws IOException {
            if (character < 0) return;
            if (character == 0 || ++count > limit)
                throw new IOException("CSV record limit or encoding violation");
            if (character == '"') {
                if (quoted) {
                    quoted = false;
                    afterQuote = true;
                } else if (fieldStart || afterQuote) {
                    quoted = true;
                    afterQuote = false;
                    fieldStart = false;
                }
            } else {
                afterQuote = false;
                if (!quoted && (character == '\n' || character == '\r')) {
                    count = 0;
                    fieldStart = true;
                } else if (!quoted && character == ',') fieldStart = true;
                else fieldStart = false;
            }
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            accept(value);
            return value;
        }

        @Override
        public int read(char[] buffer, int offset, int length) throws IOException {
            int size = super.read(buffer, offset, length);
            for (int i = 0; i < size; i++) accept(buffer[offset + i]);
            return size;
        }
    }
}
