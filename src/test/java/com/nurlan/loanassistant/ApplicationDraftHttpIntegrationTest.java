package com.nurlan.loanassistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nurlan.loanassistant.application.ApplicationRepository;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class ApplicationDraftHttpIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.12");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<ObjectNode> SAMPLES = new CopyOnWriteArrayList<>();
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @MockitoSpyBean ApplicationRepository repository;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @AfterAll
    static void saveActualResponses() throws Exception {
        Files.createDirectories(Path.of("target"));
        JSON.writerWithDefaultPrettyPrinter().writeValue(Path.of("target/http-contract-samples.json").toFile(), SAMPLES);
    }

    private ObjectNode request() {
        ObjectNode body = JSON.createObjectNode();
        body.put("businessName", "North Star Bakery").put("industry", "Food production");
        body.put("businessAgeMonths", 0).put("requestedAmount", 300000).put("termMonths", 6);
        body.put("loanPurpose", "Initial equipment").put("businessDescription", "A new bakery. Details later.");
        return body;
    }

    private HttpResponse<String> send(String method, String path, String body, String type, String... keys) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(30));
        if (type != null) builder.header("Content-Type", type);
        for (String key : keys) builder.header("Idempotency-Key", key);
        builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        SAMPLES.add(capture(method.toLowerCase(), path, response.statusCode(),
                response.headers().firstValue("content-type").orElse(""),
                response.headers().firstValue("location").orElse(""), response.body()));
        return response;
    }

    private static ObjectNode capture(String method, String path, int status,
            String contentType, String location, String rawBody) {
        ObjectNode sample = JSON.createObjectNode();
        sample.put("method", method).put("path", path).put("status", status);
        sample.put("contentType", contentType);
        sample.put("location", location);
        sample.put("body", rawBody);
        return sample;
    }

    private HttpResponse<String> post(String body, String... keys) throws Exception {
        return send("POST", "/api/applications", body, "application/json", keys);
    }

    private HttpResponse<String> create(ObjectNode body) throws Exception {
        return post(body.toString(), UUID.randomUUID().toString());
    }

    private JsonNode body(HttpResponse<String> response) throws Exception { return JSON.readTree(response.body()); }

    private void error(HttpResponse<String> response, int status, String code) throws Exception {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(body(response).path("code").asText()).isEqualTo(code);
        assertThat(body(response).path("fieldErrors").isArray()).isTrue();
        assertThat(response.body()).doesNotContain("SQLException", "stackTrace", "test_password", "INSERT INTO");
    }

    private int count(String table) { return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class); }

    @Test
    void createsReadsAndReplaysNormalizedEquivalentInputs() throws Exception {
        String key = UUID.randomUUID().toString();
        ObjectNode original = request();
        original.put("businessName", "\u2003North Star Bakery\u2003");
        String amount = original.toString().replace("300000", "300000.000");
        HttpResponse<String> created = post(amount, key);
        assertThat(created.statusCode()).isEqualTo(201);
        JsonNode saved = body(created);
        assertThat(saved.path("businessName").asText()).isEqualTo("North Star Bakery");
        assertThat(saved.path("businessAgeMonths").asInt()).isZero();
        assertThat(saved.path("dataVersion").asInt()).isEqualTo(1);
        assertThat(saved.path("lifecycleStatus").asText()).isEqualTo("DRAFT");
        assertThat(saved.path("aiStatus").asText()).isEqualTo("IDLE");
        assertThat(saved.path("aiVerdict").isNull()).isTrue();
        assertThat(saved.path("currency").asText()).isEqualTo("RUB");
        assertThat(saved.path("createdAt").asText()).endsWith("Z");
        String location = created.headers().firstValue("Location").orElseThrow();
        assertThat(location).isEqualTo("/api/applications/" + saved.path("id").asText());
        HttpResponse<String> read = send("GET", location, null, null);
        assertThat(read.statusCode()).isEqualTo(200);
        assertThat(body(read)).isEqualTo(saved);
        // Reverse property order and change decimal notation without changing content.
        ObjectNode reversed = JSON.createObjectNode();
        List<String> fields = new ArrayList<>();
        request().fieldNames().forEachRemaining(fields::add);
        for (String field : fields.reversed()) reversed.set(field, request().get(field));
        HttpResponse<String> replay = post(reversed.toString().replace("300000", "300000.00"), key.toUpperCase());
        assertThat(replay.statusCode()).isEqualTo(201);
        assertThat(body(replay)).isEqualTo(saved);
        assertThat(replay.headers().firstValue("Location")).contains(location);
        ObjectNode different = request().put("loanPurpose", "Other equipment");
        error(post(different.toString(), key), 409, "IDEMPOTENCY_KEY_CONFLICT");
    }

    @Test
    void validatesRequiredNullAndStringBoundariesAfterStrip() throws Exception {
        for (String field : List.of("businessName", "industry", "businessAgeMonths", "requestedAmount",
                "termMonths", "loanPurpose", "businessDescription")) {
            ObjectNode missing = request(); missing.remove(field);
            error(create(missing), 400, "VALIDATION_FAILED");
            error(create(request().putNull(field)), 400, "VALIDATION_FAILED");
        }
        for (String field : List.of("businessName", "industry", "loanPurpose", "businessDescription")) {
            int limit = switch (field) { case "loanPurpose" -> 1000; case "businessDescription" -> 10000; default -> 200; };
            for (String blank : List.of("", " \t\r\n\u2003")) {
                error(create(request().put(field, blank)), 400, "VALIDATION_FAILED");
            }
            String boundary = "a".repeat(limit - 2) + "😀";
            HttpResponse<String> accepted = create(request().put(field, " " + boundary + "  "));
            assertThat(accepted.statusCode()).isEqualTo(201);
            assertThat(body(accepted).path(field).asText()).isEqualTo(boundary);
            error(create(request().put(field, "a" + boundary)), 400, "VALIDATION_FAILED");
        }
        // Java strip preserves NBSP, and interior whitespace is unchanged.
        assertThat(create(request().put("businessName", " ")).statusCode()).isEqualTo(201);
        HttpResponse<String> interior = create(request().put("industry", "  Food  production  "));
        assertThat(body(interior).path("industry").asText()).isEqualTo("Food  production");
    }

    @Test
    void validatesNumericBoundariesAndExactDecimalPrecision() throws Exception {
        for (String amount : List.of("300000", "300000.00", "300000.000", "300000.01", "5000000", "3e5")) {
            assertThat(post(request().toString().replace("300000", amount), UUID.randomUUID().toString()).statusCode())
                    .as(amount).isEqualTo(201);
        }
        for (String amount : List.of("299999.99", "5000000.01", "300000.001", "300000.000000000000001")) {
            error(post(request().toString().replace("300000", amount), UUID.randomUUID().toString()), 400, "VALIDATION_FAILED");
        }
        for (int term : List.of(6, 36)) assertThat(create(request().put("termMonths", term)).statusCode()).isEqualTo(201);
        for (int term : List.of(5, 37)) error(create(request().put("termMonths", term)), 400, "VALIDATION_FAILED");
        for (int age : List.of(0, Integer.MAX_VALUE)) assertThat(create(request().put("businessAgeMonths", age)).statusCode()).isEqualTo(201);
        error(create(request().put("businessAgeMonths", -1)), 400, "VALIDATION_FAILED");
        error(create(request().put("businessAgeMonths", 2147483648L)), 400, "INVALID_REQUEST");
    }

    @Test
    void rejectsMalformedJsonTypesPropertiesAndHeaders() throws Exception {
        for (String field : List.of("businessName", "industry", "loanPurpose", "businessDescription")) {
            error(create(request().put(field, 12)), 400, "INVALID_REQUEST");
        }
        for (String field : List.of("businessAgeMonths", "requestedAmount", "termMonths")) {
            error(create(request().put(field, "6")), 400, "INVALID_REQUEST");
            error(create(request().put(field, true)), 400, "INVALID_REQUEST");
        }
        error(create(request().put("termMonths", 6.5)), 400, "INVALID_REQUEST");
        error(create(request().put("extra", 1)), 400, "INVALID_REQUEST");
        String duplicate = request().toString().replace("{", "{\"businessName\":\"duplicate\",");
        for (String invalid : List.of(duplicate, "{", "[]", "null", request() + " {}", "")) {
            error(post(invalid, UUID.randomUUID().toString()), 400, "INVALID_REQUEST");
        }
        error(post(request().toString()), 400, "INVALID_REQUEST");
        for (String key : List.of("", "bad", "1-1-1-1-1", UUID.randomUUID() + "," + UUID.randomUUID())) {
            error(post(request().toString(), key), 400, "INVALID_REQUEST");
        }
        String key = UUID.randomUUID().toString();
        error(post(request().toString(), key, key), 400, "INVALID_REQUEST");
        error(send("POST", "/api/applications", request().toString(), "text/plain", key), 415, "UNSUPPORTED_MEDIA_TYPE");
        error(send("GET", "/api/applications/not-a-uuid", null, null), 400, "INVALID_REQUEST");
        error(send("GET", "/api/applications/1-1-1-1-1", null, null), 400, "INVALID_REQUEST");
        error(send("GET", "/api/applications/" + UUID.randomUUID(), null, null), 404, "APPLICATION_NOT_FOUND");
    }

    @Test
    void rejectsUnstorableStringsBeforePersistenceAndAllowsKeyReuse() throws Exception {
        for (String field : List.of("businessName", "industry", "loanPurpose", "businessDescription")) {
            for (String escaped : List.of("A\\u0000B", "A\\uD800B", "A\\uDC00B",
                    "A\\uD800", "\\uDC00A", "\\uD800\\uD800")) {
                String key = UUID.randomUUID().toString();
                int applications = count("application_drafts");
                int keys = count("application_creation_keys");
                // Keep invalid UTF-16 escaped on the wire to avoid client-side replacement.
                String invalid = request().put(field, "WIRE_VALUE").toString().replace("WIRE_VALUE", escaped);
                HttpResponse<String> rejected = post(invalid, key);
                error(rejected, 400, "VALIDATION_FAILED");
                assertThat(body(rejected).path("fieldErrors").findValuesAsText("field")).contains(field);
                assertThat(count("application_drafts")).isEqualTo(applications);
                assertThat(count("application_creation_keys")).isEqualTo(keys);
                HttpResponse<String> corrected = post(request().toString(), key);
                assertThat(corrected.statusCode()).isEqualTo(201);
                assertThat(count("application_drafts")).isEqualTo(applications + 1);
                assertThat(count("application_creation_keys")).isEqualTo(keys + 1);
            }
            String key = UUID.randomUUID().toString();
            String paired = request().put(field, "WIRE_VALUE").toString()
                    .replace("WIRE_VALUE", "A\\uD83D\\uDE00B");
            HttpResponse<String> saved = post(paired, key);
            assertThat(saved.statusCode()).isEqualTo(201);
            assertThat(body(saved).path(field).asText()).isEqualTo("A\uD83D\uDE00B");
            assertThat(body(post(paired, key))).isEqualTo(body(saved));
            // Other controls and decomposed Unicode remain unchanged.
            String preserved = "A\tB\nC\u0001e\u0301";
            HttpResponse<String> controls = create(request().put(field, preserved));
            assertThat(controls.statusCode()).isEqualTo(201);
            assertThat(body(controls).path(field).asText()).isEqualTo(preserved);
        }
        String malformed = request().toString().replace("North Star Bakery", "A\\uD80XB");
        error(post(malformed, UUID.randomUUID().toString()), 400, "INVALID_REQUEST");
    }

    @Test
    void exportsPrecisionRegressionThroughTheActualCapturePath() throws Exception {
        HttpResponse<String> response = create(request().put("requestedAmount", new java.math.BigDecimal("300000.01")));
        assertThat(response.statusCode()).isEqualTo(201);
        String valid = response.body();
        assertThat(valid).contains("300000.01");
        String invalid = valid.replace("300000.01", "300000.000000000001");
        String location = response.headers().firstValue("location").orElseThrow();
        ObjectNode good = capture("post", "/api/applications", 201, "application/json", location, valid);
        ObjectNode bad = capture("post", "/api/applications", 201, "application/json", location, invalid);
        assertThat(bad.path("body").textValue()).contains("300000.000000000001");
        Files.createDirectories(Path.of("target"));
        JSON.writerWithDefaultPrettyPrinter().writeValue(
                Path.of("target/precision-regression-samples.json").toFile(), List.of(good, bad));
    }

    @Test
    void invalidRequestDoesNotReserveKey() throws Exception {
        String key = UUID.randomUUID().toString();
        int keys = count("application_creation_keys");
        error(post(request().put("requestedAmount", 1).toString(), key), 400, "VALIDATION_FAILED");
        assertThat(count("application_creation_keys")).isEqualTo(keys);
        assertThat(post(request().toString(), key).statusCode()).isEqualTo(201);
    }

    @Test
    void concurrentSameKeyReturnsInProgressWithoutDuplicates() throws Exception {
        String key = UUID.randomUUID().toString();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        int applications = count("application_drafts");
        int keys = count("application_creation_keys");
        doAnswer(invocation -> {
            entered.countDown();
            if (!release.await(20, TimeUnit.SECONDS)) throw new IllegalStateException("Test coordination timed out");
            return invocation.callRealMethod();
        }).when(repository).insert(any(), any());
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<HttpResponse<String>> first = executor.submit(() -> post(request().toString(), key));
            try {
                assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
                error(post(request().toString(), key), 409, "OPERATION_IN_PROGRESS");
                assertThat(count("application_drafts")).isEqualTo(applications);
            } finally { release.countDown(); }
            HttpResponse<String> completed = first.get(20, TimeUnit.SECONDS);
            assertThat(completed.statusCode()).isEqualTo(201);
            HttpResponse<String> replay = post(request().toString(), key);
            assertThat(replay.statusCode()).isEqualTo(201);
            assertThat(body(replay)).isEqualTo(body(completed));
        }
        assertThat(count("application_drafts")).isEqualTo(applications + 1);
        assertThat(count("application_creation_keys")).isEqualTo(keys + 1);
    }

    @Test
    void failureBetweenWritesAndAfterBothWritesRollsBackAndAllowsRetry() throws Exception {
        for (boolean afterInsert : List.of(false, true)) {
            String key = UUID.randomUUID().toString();
            int applications = count("application_drafts");
            int keys = count("application_creation_keys");
            doAnswer(invocation -> {
                if (afterInsert) invocation.callRealMethod();
                throw new IllegalStateException("Simulated storage failure with secret SQL");
            }).when(repository).insert(any(), any());
            try {
                error(post(request().toString(), key), 500, "INTERNAL_ERROR");
                assertThat(count("application_drafts")).isEqualTo(applications);
                assertThat(count("application_creation_keys")).isEqualTo(keys);
            } finally {
                doCallRealMethod().when(repository).insert(any(), any());
            }
            assertThat(post(request().toString(), key).statusCode()).isEqualTo(201);
        }
    }

    private HttpResponse<String> put(String path, ObjectNode fields, long version, String key) throws Exception {
        return send("PUT", path, fields.deepCopy().put("expectedDataVersion", version).toString(),
                "application/json", key);
    }

    @Test
    void versionHistoryAndDurableOperationResults() throws Exception {
        String key = UUID.randomUUID().toString();
        var first = post(request().toString(), key);
        String path = first.headers().firstValue("location").orElseThrow();
        var noop = put(path, request().put("businessName", "  North Star Bakery "), 1, key);
        assertThat(noop.body()).isEqualTo(first.body());
        String changeKey = UUID.randomUUID().toString();
        ObjectNode changed = request().put("loanPurpose", "More equipment")
                .put("requestedAmount", new java.math.BigDecimal("300000.01"));
        var second = put(path, changed, 1, changeKey);
        assertThat(second.statusCode()).isEqualTo(200);
        assertThat(body(second).path("dataVersion").asInt()).isEqualTo(2);
        assertThat(body(second).path("createdAt")).isEqualTo(body(first).path("createdAt"));
        assertThat(send("GET", path, null, null).body()).isEqualTo(second.body());
        assertThat(send("GET", path + "/versions/1", null, null).body()).isEqualTo(first.body());
        assertThat(send("GET", path + "/versions/2", null, null).body()).isEqualTo(second.body());
        assertThat(post(request().toString(), key).body()).isEqualTo(first.body());
        assertThat(put(path, request(), 1, key).body()).isEqualTo(noop.body());
        error(put(path, changed, 1, key), 409, "IDEMPOTENCY_KEY_CONFLICT");
        error(put(path, changed, 2, changeKey), 409, "IDEMPOTENCY_KEY_CONFLICT");
        error(put(path, changed, 1, UUID.randomUUID().toString()), 409, "DATA_VERSION_CONFLICT");
        var third = put(path, request().put("businessName", "Third"), 2, UUID.randomUUID().toString());
        assertThat(body(third).path("dataVersion").asInt()).isEqualTo(3);
        assertThat(put(path, changed, 1, changeKey).body()).isEqualTo(second.body());
        assertThat(put(path, request(), 1, key).body()).isEqualTo(first.body());
        assertThat(post(request().toString(), key).body()).isEqualTo(first.body());
        String other = create(request()).headers().firstValue("location").orElseThrow();
        assertThat(put(other, changed, 1, key).statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM application_versions WHERE id = ?",
                Integer.class, UUID.fromString(path.substring(path.lastIndexOf('/') + 1)))).isEqualTo(3);
    }

    @Test
    void updateValidationAndMissingResources() throws Exception {
        String path = create(request()).headers().firstValue("location").orElseThrow();
        String key = UUID.randomUUID().toString();
        assertThat(put(path, request(), 1, key).statusCode()).isEqualTo(200);
        for (long invalid : List.of(0L, -1L, 2147483648L)) {
            var response = put(path, request(), invalid, key);
            error(response, 400, "VALIDATION_FAILED");
            assertThat(body(response).path("fieldErrors").findValuesAsText("field")).contains("expectedDataVersion");
        }
        error(put(path, request(), Integer.MAX_VALUE, UUID.randomUUID().toString()), 409, "DATA_VERSION_CONFLICT");
        for (Object value : List.of("1", true, 1.5)) {
            ObjectNode invalid = request();
            invalid.set("expectedDataVersion", JSON.valueToTree(value));
            error(send("PUT", path, invalid.toString(), "application/json", key), 400, "INVALID_REQUEST");
        }
        for (String body : List.of(request().toString(), request().putNull("expectedDataVersion").toString()))
            error(send("PUT", path, body, "application/json", key), 400, "VALIDATION_FAILED");
        for (String field : List.of("businessName", "industry", "loanPurpose", "businessDescription")) {
            error(put(path, request().put(field, "  "), 1, key), 400, "VALIDATION_FAILED");
            int limit = switch (field) { case "loanPurpose" -> 1000; case "businessDescription" -> 10000; default -> 200; };
            error(put(path, request().put(field, "x".repeat(limit - 1) + "😀"), 1, key), 400, "VALIDATION_FAILED");
            for (String escaped : List.of("A\\u0000B", "A\\uD800B", "A\\uDC00B")) {
                String invalid = request().put(field, "WIRE").put("expectedDataVersion", 1).toString().replace("WIRE", escaped);
                error(send("PUT", path, invalid, "application/json", key), 400, "VALIDATION_FAILED");
            }
        }
        for (String amount : List.of("300000.001", "300000.000000000001", "299999.99", "5000000.01")) {
            String invalid = request().put("expectedDataVersion", 1).toString().replace("300000", amount);
            error(send("PUT", path, invalid, "application/json", key), 400, "VALIDATION_FAILED");
        }
        String valid = request().put("expectedDataVersion", 1).toString();
        for (String invalid : List.of("{", "null", "[]", valid + " {}", valid.replace("{", "{\"expectedDataVersion\":1,"),
                request().put("extra", 1).put("expectedDataVersion", 1).toString(),
                request().put("termMonths", "6").put("expectedDataVersion", 1).toString())) {
            error(send("PUT", path, invalid, "application/json", key), 400, "INVALID_REQUEST");
        }
        error(send("PUT", path, valid, "application/json"), 400, "INVALID_REQUEST");
        error(send("PUT", path, valid, "application/json", key, key), 400, "INVALID_REQUEST");
        error(send("PUT", path, valid, "text/plain", key), 415, "UNSUPPORTED_MEDIA_TYPE");
        error(put("/api/applications/bad", request(), 1, key), 400, "INVALID_REQUEST");
        error(put("/api/applications/" + UUID.randomUUID(), request(), 1, key), 404, "APPLICATION_NOT_FOUND");
        for (String invalid : List.of("0", "-1", "2147483648", "1.5", "bad"))
            error(send("GET", path + "/versions/" + invalid, null, null), 400, "INVALID_REQUEST");
        error(send("GET", "/api/applications/bad/versions/1", null, null), 400, "INVALID_REQUEST");
        error(send("GET", "/api/applications/" + UUID.randomUUID() + "/versions/1", null, null), 404, "APPLICATION_NOT_FOUND");
        error(send("GET", path + "/versions/2", null, null), 404, "APPLICATION_VERSION_NOT_FOUND");
    }

    @Test
    void concurrentEditsCoordinateThroughPostgres() throws Exception {
        for (boolean noop : List.of(false, true)) {
            String path = create(request()).headers().firstValue("location").orElseThrow();
            String key = UUID.randomUUID().toString();
            CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
            java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
            doAnswer(invocation -> {
                var locked = invocation.callRealMethod();
                if (calls.getAndIncrement() == 0) {
                    entered.countDown();
                    if (!release.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out");
                }
                return locked;
            }).when(repository).lock(any());

            try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
                Future<HttpResponse<String>> first = executor.submit(() ->
                        put(path, noop ? request() : request().put("industry", "First"), 1, key));
                try {
                    assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
                    error(put(path, request(), 1, key), 409, "OPERATION_IN_PROGRESS");
                    // Observe the second transaction's real row lock wait via pg_stat_activity.
                    Future<HttpResponse<String>> second = executor.submit(() ->
                            put(path, request().put("industry", "Second"), 1, UUID.randomUUID().toString()));
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                    boolean waiting = false;
                    while (System.nanoTime() < deadline) {
                        waiting = Boolean.TRUE.equals(jdbc.queryForObject("""
                                SELECT EXISTS (SELECT 1 FROM pg_stat_activity
                                WHERE datname = current_database() AND wait_event_type = 'Lock'
                                AND (query LIKE 'SELECT * FROM application_drafts%FOR UPDATE%'
                                  OR query LIKE 'SELECT id FROM application_drafts%FOR UPDATE%'))
                                """, Boolean.class));
                        if (waiting) break;
                        Thread.onSpinWait();
                    }
                    assertThat(waiting).isTrue();
                    release.countDown();
                    var result = second.get(10, TimeUnit.SECONDS);
                    if (noop) {
                        assertThat(result.statusCode()).isEqualTo(200);
                        assertThat(body(result).path("dataVersion").asInt()).isEqualTo(2);
                    } else error(result, 409, "DATA_VERSION_CONFLICT");
                } finally { release.countDown(); }
                assertThat(first.get(10, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
            } finally { reset(repository); }
        }
    }

    @Test
    void editRollbackAtEveryWriteAllowsRetry() throws Exception {
        for (String failure : List.of("replace", "snapshot", "complete")) {
            String path = create(request()).headers().firstValue("location").orElseThrow();
            String key = UUID.randomUUID().toString();
            int snapshots = count("application_versions"), keys = count("application_edit_keys");
            org.mockito.stubbing.Answer<Object> fail = invocation -> {
                invocation.callRealMethod();
                throw new IllegalStateException("Test storage failure");
            };
            switch (failure) {
                case "replace" -> doAnswer(fail).when(repository).replace(any(), any(), anyInt());
                case "snapshot" -> doAnswer(fail).when(repository).snapshot(any());
                default -> doAnswer(fail).when(repository).completeEdit(any(), any(), anyInt());
            }
            try {
                error(put(path, request().put("industry", "Changed"), 1, key), 500, "INTERNAL_ERROR");
                assertThat(count("application_versions")).isEqualTo(snapshots);
                assertThat(count("application_edit_keys")).isEqualTo(keys);
                assertThat(body(send("GET", path, null, null)).path("dataVersion").asInt()).isEqualTo(1);
            } finally { reset(repository); }
            assertThat(put(path, request().put("industry", "Changed"), 1, key).statusCode()).isEqualTo(200);
        }
    }

    @Test
    void boundedRowWaitRollsBackReservationAndAllowsRetry() throws Exception {
        String path = create(request()).headers().firstValue("location").orElseThrow();
        UUID id = UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
        String key = UUID.randomUUID().toString();
        int keys = count("application_edit_keys");
        try (var connection = java.sql.DriverManager.getConnection(POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(), POSTGRES.getPassword())) {
            connection.setAutoCommit(false);
            try (var statement = connection.prepareStatement("SELECT * FROM application_drafts WHERE id = ? FOR UPDATE")) {
                statement.setObject(1, id); statement.executeQuery().close();
            }
            long started = System.nanoTime();
            error(put(path, request().put("industry", "Changed"), 1, key), 409, "OPERATION_IN_PROGRESS");
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(10));
            assertThat(count("application_edit_keys")).isEqualTo(keys);
            connection.rollback();
        }
        assertThat(put(path, request().put("industry", "Changed"), 1, key).statusCode()).isEqualTo(200);
        String staleKey = UUID.randomUUID().toString();
        error(put(path, request().put("industry", "Changed"), 1, staleKey), 409, "DATA_VERSION_CONFLICT");
        assertThat(put(path, request().put("industry", "Changed"), 2, staleKey).statusCode()).isEqualTo(200);
    }

    @Test
    void creationSnapshotFailureRollsBackAllWrites() throws Exception {
        String key = UUID.randomUUID().toString();
        int drafts = count("application_drafts"), versions = count("application_versions"), keys = count("application_creation_keys");
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("Test failure after snapshot");
        }).when(repository).snapshot(any());
        try {
            error(post(request().toString(), key), 500, "INTERNAL_ERROR");
            assertThat(count("application_drafts")).isEqualTo(drafts);
            assertThat(count("application_versions")).isEqualTo(versions);
            assertThat(count("application_creation_keys")).isEqualTo(keys);
        } finally { reset(repository); }
        assertThat(post(request().toString(), key).statusCode()).isEqualTo(201);
    }
}
