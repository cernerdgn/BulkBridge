package com.bulkbridge;

import static org.junit.jupiter.api.Assertions.*;

import com.bulkbridge.dataimport.entity.ImportJob;
import com.bulkbridge.dataimport.repository.ImportJobRepository;
import com.bulkbridge.dataimport.service.JobLifecycle;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "bulkbridge.auth.password=integration-password",
            "bulkbridge.import.storage-directory=target/integration-uploads",
            "bulkbridge.import.chunk-size=100",
            "bulkbridge.import.max-file-bytes=2000000",
            "bulkbridge.import.core-pool-size=2",
            "bulkbridge.import.max-pool-size=2",
            "bulkbridge.import.queue-capacity=2"
        })
@Timeout(90)
class ImportApiIT {
    private static final String HEADER =
            "Customer ID,First Name,Last Name,National ID,Email,Phone,Birth Date,Created Date\r\n";
    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();
    private final String auth =
            "Basic "
                    + Base64.getEncoder()
                            .encodeToString(
                                    "admin:integration-password".getBytes(StandardCharsets.UTF_8));

    @Value("${local.server.port}")
    int port;

    @Autowired JdbcTemplate jdbc;
    @Autowired ImportJobRepository jobs;
    @Autowired JobLifecycle lifecycle;
    @Autowired com.bulkbridge.config.ImportProperties properties;

    @Autowired
    @Qualifier("importExecutor")
    ThreadPoolTaskExecutor executor;

    @BeforeEach
    void resetTestDatabase() throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (executor.getActiveCount() > 0 || executor.getQueueSize() > 0) {
            if (System.nanoTime() > deadline) fail("Worker did not finish");
            Thread.sleep(20);
        }
        jdbc.execute(
                "TRUNCATE TABLE import_errors, customers, import_jobs RESTART IDENTITY CASCADE");
    }

    @Test
    void requiresAuthenticationAndUploadHeader() throws Exception {
        assertEquals(
                401,
                client.send(
                                HttpRequest.newBuilder(uri("/api/v1/imports")).GET().build(),
                                HttpResponse.BodyHandlers.ofString())
                        .statusCode());
        assertEquals(
                200,
                client.send(
                                HttpRequest.newBuilder(uri("/actuator/health")).GET().build(),
                                HttpResponse.BodyHandlers.ofString())
                        .statusCode());
        assertEquals(400, upload("sample.csv", HEADER + row(1, false), false).statusCode());
        assertEquals(0, jobs.count());
    }

    @Test
    void rejectsBadFilesAndOversizedUploadsWithoutCreatingJobs() throws Exception {
        assertEquals(400, upload("../outside.csv", HEADER + row(1, false), true).statusCode());
        assertEquals(400, upload("sample.txt", HEADER + row(1, false), true).statusCode());
        assertEquals(400, upload("sample.csv", "wrong,header\n", true).statusCode());
        assertEquals(413, upload("sample.csv", HEADER + "x".repeat(2_000_001), true).statusCode());
        assertEquals(0, jobs.count());
    }

    @Test
    void importsTenThousandRowsAndExportsAccurateReports() throws Exception {
        StringBuilder csv = new StringBuilder(HEADER);
        for (int i = 0; i < 10_000; i++) {
            int position = i % 100;
            csv.append(row(position >= 95 ? i - 95 : i, position >= 90 && position < 95));
        }
        var accepted = upload("functional.csv", csv.toString(), true);
        assertEquals(202, accepted.statusCode(), accepted.body());
        String id = json.readTree(accepted.body()).get("id").asText();
        assertEquals(
                "/api/v1/imports/" + id, accepted.headers().firstValue("Location").orElseThrow());
        var job = awaitJob(id);
        assertCounts(job, 10_000, 9_000, 500, 500);
        assertEquals("PARTIALLY_COMPLETED", job.get("status").asText());
        assertEquals(10_000, job.get("totalCount").asLong());
        assertEquals(100, job.get("progressPercent").asDouble());
        assertEquals(9000L, jdbc.queryForObject("SELECT count(*) FROM customers", Long.class));
        assertFalse(job.has("storagePath"));
        Path stored = Path.of(jobs.findById(UUID.fromString(id)).orElseThrow().getStoragePath());
        assertTrue(Files.exists(stored));
        assertNotEquals("functional.csv", stored.getFileName().toString());
        assertEquals(
                1000,
                json.readTree(get("/api/v1/imports/" + id + "/errors?size=100").body())
                        .get("totalElements")
                        .asInt());
        assertEquals(
                1,
                json.readTree(get("/api/v1/imports?size=1").body()).get("totalElements").asInt());
        assertCounts(
                json.readTree(get("/api/v1/imports/" + id + "/summary").body()),
                10_000,
                9000,
                500,
                500);
        var exported = get("/api/v1/imports/" + id + "/errors/export");
        assertEquals(200, exported.statusCode());
        assertEquals(1001, exported.body().lines().count());
        assertFalse(exported.body().contains("example.com"));
        assertTrue(exported.headers().firstValue("Content-Disposition").orElseThrow().contains(id));

        // Reupload proves cross-file duplicates are counted without exists-per-row queries.
        String repeatId =
                json.readTree(upload("repeat.csv", csv.toString(), true).body()).get("id").asText();
        assertCounts(awaitJob(repeatId), 10_000, 0, 500, 9500);
        assertEquals(9000L, jdbc.queryForObject("SELECT count(*) FROM customers", Long.class));
    }

    @Test
    void concurrentFilesDoNotInsertTheSameCustomersTwice() throws Exception {
        StringBuilder csv = new StringBuilder(HEADER);
        for (int i = 0; i < 300; i++) csv.append(row(i, false));
        var firstRequest = request("one.csv", csv.toString(), true);
        var secondRequest = request("two.csv", csv.toString(), true);
        var first = client.sendAsync(firstRequest, HttpResponse.BodyHandlers.ofString());
        var second = client.sendAsync(secondRequest, HttpResponse.BodyHandlers.ofString());
        var firstResponse = first.get();
        var secondResponse = second.get();
        assertEquals(202, firstResponse.statusCode(), firstResponse.body());
        assertEquals(202, secondResponse.statusCode(), secondResponse.body());
        var firstJob = awaitJob(json.readTree(firstResponse.body()).get("id").asText());
        var secondJob = awaitJob(json.readTree(secondResponse.body()).get("id").asText());
        assertEquals(
                300, firstJob.get("successCount").asInt() + secondJob.get("successCount").asInt());
        assertEquals(
                300,
                firstJob.get("duplicateCount").asInt() + secondJob.get("duplicateCount").asInt());
        assertEquals(300L, jdbc.queryForObject("SELECT count(*) FROM customers", Long.class));
    }

    @Test
    void failedChunkRollsBackButKeepsPreviousChunk() throws Exception {
        jdbc.execute(
                """
                CREATE OR REPLACE FUNCTION reject_test_error() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN RAISE EXCEPTION 'Test chunk failure'; END $$
                """);
        jdbc.execute(
                "CREATE TRIGGER reject_test_error BEFORE INSERT ON import_errors FOR EACH ROW EXECUTE FUNCTION reject_test_error()");
        try {
            StringBuilder csv = new StringBuilder(HEADER);
            for (int i = 0; i < 200; i++) csv.append(row(i, i == 199));
            String id =
                    json.readTree(upload("rollback.csv", csv.toString(), true).body())
                            .get("id")
                            .asText();
            var job = awaitJob(id);
            assertEquals("FAILED", job.get("status").asText());
            assertCounts(job, 100, 100, 0, 0);
            assertEquals(100L, jdbc.queryForObject("SELECT count(*) FROM customers", Long.class));
            assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM import_errors", Long.class));
        } finally {
            jdbc.execute("DROP TRIGGER reject_test_error ON import_errors");
            jdbc.execute("DROP FUNCTION reject_test_error()");
        }
    }

    @Test
    void rejectsWhenBoundedExecutorIsFullAndRecordsFailedJob() throws Exception {
        CountDownLatch started = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        Runnable block =
                () -> {
                    started.countDown();
                    try {
                        release.await(20, TimeUnit.SECONDS);
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                    }
                };
        try {
            executor.execute(block);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (started.getCount() == 2 && System.nanoTime() < deadline) Thread.sleep(10);
            assertEquals(1, started.getCount());
            executor.execute(block);
            assertTrue(started.await(5, TimeUnit.SECONDS));
            executor.execute(block);
            executor.execute(block);
            var response = upload("busy.csv", HEADER + row(1, false), true);
            assertEquals(503, response.statusCode(), response.body());
            assertEquals("10", response.headers().firstValue("Retry-After").orElseThrow());
            String id = json.readTree(response.body()).get("jobId").asText();
            assertEquals("FAILED", awaitJob(id).get("status").asText());
            assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM customers", Long.class));
        } finally {
            release.countDown();
        }
    }

    @Test
    void onlyOneWorkerCanClaimAJob() {
        var job = jobs.saveAndFlush(new ImportJob("claim.csv", "test/claim.csv", 100));
        assertTrue(lifecycle.claim(job.getId()));
        assertFalse(lifecycle.claim(job.getId()));
    }

    @Test
    void recordLimitFailsJobAndPreservesAlreadyCommittedChunks() throws Exception {
        long previous = properties.getMaxRecords();
        properties.setMaxRecords(150);
        try {
            StringBuilder csv = new StringBuilder(HEADER);
            for (int i = 0; i < 151; i++) csv.append(row(i, false));
            String id =
                    json.readTree(upload("limit.csv", csv.toString(), true).body())
                            .get("id")
                            .asText();
            var job = awaitJob(id);
            assertEquals("FAILED", job.get("status").asText());
            assertCounts(job, 100, 100, 0, 0);
        } finally {
            properties.setMaxRecords(previous);
        }
    }

    @Test
    void malformedColumnCountIsReportedAndFollowingRecordIsProcessed() throws Exception {
        String id =
                json.readTree(
                                upload("columns.csv", HEADER + "too,few\r\n" + row(1, false), true)
                                        .body())
                        .get("id")
                        .asText();
        assertCounts(awaitJob(id), 2, 1, 1, 0);
        var error =
                json.readTree(get("/api/v1/imports/" + id + "/errors").body())
                        .get("content")
                        .get(0);
        assertEquals("PARSE", error.get("type").asText());
        assertEquals(2, error.get("rowNumber").asInt());
    }

    @Test
    void reportIsNotExportedWhileJobIsStillPending() throws Exception {
        var job = jobs.saveAndFlush(new ImportJob("pending.csv", "test/pending.csv", 100));
        var response = get("/api/v1/imports/" + job.getId() + "/errors/export");
        assertEquals(409, response.statusCode());
        assertEquals("IMP1005", json.readTree(response.body()).get("code").asText());
    }

    @Test
    void aConflictOnOneKeyDoesNotIncorrectlyReserveTheOtherKey() throws Exception {
        String firstId =
                json.readTree(upload("existing.csv", HEADER + row(1, false), true).body())
                        .get("id")
                        .asText();
        assertCounts(awaitJob(firstId), 1, 1, 0, 0);
        String csv = HEADER + row(2, false).replaceFirst("C2,", "C1,") + row(2, false);
        String id = json.readTree(upload("cross-key.csv", csv, true).body()).get("id").asText();
        assertCounts(awaitJob(id), 2, 1, 0, 1);
        assertEquals(2L, jdbc.queryForObject("SELECT count(*) FROM customers", Long.class));
    }

    @Test
    void boundsPaginationAndDocumentsApi() throws Exception {
        assertEquals(400, get("/api/v1/imports?size=101").statusCode());
        assertEquals(400, get("/api/v1/imports?page=-1").statusCode());
        assertEquals(400, get("/api/v1/imports/not-a-uuid").statusCode());
        assertEquals(404, get("/api/v1/imports/" + UUID.randomUUID()).statusCode());
        var docs = get("/v3/api-docs");
        assertEquals(200, docs.statusCode(), docs.body());
        assertTrue(docs.body().contains("/api/v1/imports"));
    }

    @Test
    void malformedCsvFailsWithoutLeakingItsContents() throws Exception {
        String content = HEADER + row(1, false) + "\"private-customer-value";
        String id = json.readTree(upload("broken.csv", content, true).body()).get("id").asText();
        var job = awaitJob(id);
        assertEquals("FAILED", job.get("status").asText());
        assertFalse(job.toString().contains("private-customer-value"));
        assertEquals(0, job.get("processedCount").asInt());
    }

    private void assertCounts(
            JsonNode job, long processed, long success, long error, long duplicate) {
        assertEquals(processed, job.get("processedCount").asLong(), job.toString());
        assertEquals(success, job.get("successCount").asLong(), job.toString());
        assertEquals(error, job.get("errorCount").asLong(), job.toString());
        assertEquals(duplicate, job.get("duplicateCount").asLong(), job.toString());
        assertEquals(processed, success + error + duplicate);
    }

    private JsonNode awaitJob(String id) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (System.nanoTime() < deadline) {
            var job = json.readTree(get("/api/v1/imports/" + id).body());
            String status = job.get("status").asText();
            if (!status.equals("PENDING") && !status.equals("PROCESSING")) return job;
            Thread.sleep(100);
        }
        throw new AssertionError("Job did not finish: " + id);
    }

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(
                HttpRequest.newBuilder(uri(path)).header("Authorization", auth).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> upload(String name, String csv, boolean header) throws Exception {
        return client.send(request(name, csv, header), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest request(String name, String csv, boolean header) {
        String boundary = "BulkBridgeTestBoundary";
        String body =
                "--"
                        + boundary
                        + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                        + name
                        + "\"\r\nContent-Type: text/csv\r\n\r\n"
                        + csv
                        + "\r\n--"
                        + boundary
                        + "--\r\n";
        var builder =
                HttpRequest.newBuilder(uri("/api/v1/imports"))
                        .timeout(Duration.ofSeconds(20))
                        .header("Authorization", auth)
                        .header("Content-Type", "multipart/form-data; boundary=" + boundary);
        if (header) builder.header("X-Requested-With", "BulkBridge");
        return builder.POST(HttpRequest.BodyPublishers.ofString(body)).build();
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private String row(int id, boolean invalid) {
        String nine = Integer.toString(100_000_000 + id);
        int odd = 0, even = 0;
        for (int i = 0; i < 9; i++) {
            if (i % 2 == 0) odd += nine.charAt(i) - '0';
            else even += nine.charAt(i) - '0';
        }
        int tenth = Math.floorMod(odd * 7 - even, 10);
        String national = nine + tenth + ((odd + even + tenth) % 10);
        return "C"
                + id
                + ",Synthetic,Customer,"
                + national
                + ","
                + (invalid ? "invalid" : "test@example.com")
                + ",,2000-01-01,2026-01-01\r\n";
    }
}
