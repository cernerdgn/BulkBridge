package com.bulkbridge.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.nio.file.Path;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "bulkbridge.import")
public class ImportProperties {
    @Min(1)
    @Max(2000)
    private int chunkSize = 1000;

    @Min(1)
    @Max(1_000_000)
    private long maxRecords = 1_000_000;

    @Min(1)
    private long maxFileBytes = 250L * 1024 * 1024;

    @Min(1024)
    @Max(1_048_576)
    private int maxRecordChars = 16_384;

    @NotNull private Path storageDirectory = Path.of("storage");

    @Min(1)
    private int corePoolSize = 2;

    @Min(1)
    private int maxPoolSize = 4;

    @Min(0)
    private int queueCapacity = 10;
}
