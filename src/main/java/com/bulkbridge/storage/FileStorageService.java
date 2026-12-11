package com.bulkbridge.storage;

import com.bulkbridge.common.exception.ApiException;
import com.bulkbridge.common.message.MessageCode;
import com.bulkbridge.config.ImportProperties;
import com.bulkbridge.dataimport.processing.reader.CsvReader;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class FileStorageService {
    private final ImportProperties properties;

    public FileStorageService(ImportProperties properties) {
        this.properties = properties;
    }

    public StoredFile store(MultipartFile upload) throws IOException {
        String name = upload.getOriginalFilename();
        if (name == null
                || name.isBlank()
                || name.length() > 255
                || name.contains("/")
                || name.contains("\\")
                || name.chars().anyMatch(Character::isISOControl)
                || !name.toLowerCase(Locale.ROOT).endsWith(".csv")
                || upload.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, MessageCode.INVALID_FILE);
        }
        if (upload.getSize() > properties.getMaxFileBytes()) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, MessageCode.FILE_SIZE_EXCEEDED);
        }
        Path root = properties.getStorageDirectory().toAbsolutePath().normalize();
        Files.createDirectories(root);
        Path file = root.resolve(UUID.randomUUID() + ".csv");
        try {
            try {
                Files.createFile(
                        file,
                        PosixFilePermissions.asFileAttribute(
                                PosixFilePermissions.fromString("rw-------")));
            } catch (UnsupportedOperationException ignored) {
                Files.createFile(file);
            }
            long size = 0;
            try (var input = upload.getInputStream();
                    var output = Files.newOutputStream(file)) {
                byte[] buffer = new byte[64 * 1024];
                int length;
                while ((length = input.read(buffer)) != -1) {
                    size += length;
                    if (size > properties.getMaxFileBytes()) {
                        throw new ApiException(
                                HttpStatus.PAYLOAD_TOO_LARGE, MessageCode.FILE_SIZE_EXCEEDED);
                    }
                    output.write(buffer, 0, length);
                }
            }
            try (CsvReader ignored = new CsvReader(file, properties.getMaxRecordChars())) {
                // Header/content parsing validates the format; a client MIME type is not trusted.
            } catch (IOException invalid) {
                throw new ApiException(HttpStatus.BAD_REQUEST, MessageCode.INVALID_FILE);
            }
            return new StoredFile(name, file, size);
        } catch (IOException | RuntimeException exception) {
            Files.deleteIfExists(file);
            throw exception;
        }
    }

    public record StoredFile(String originalName, Path path, long size) {}
}
