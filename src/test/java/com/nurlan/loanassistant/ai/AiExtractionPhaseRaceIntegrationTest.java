package com.nurlan.loanassistant.ai;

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
import java.sql.DriverManager;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "loan.ai.mode=REAL")
@Testcontainers
@Import(AiExtractionPhaseRaceIntegrationTest.LocalAdapter.class)
class AiExtractionPhaseRaceIntegrationTest {
    @Container static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17.12");
    static final ObjectMapper JSON = new ObjectMapper();
    static final List<ObjectNode> SAMPLES = new CopyOnWriteArrayList<>();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", DB::getJdbcUrl);
        p.add("spring.datasource.username", DB::getUsername);
        p.add("spring.datasource.password", DB::getPassword);
    }
    @TestConfiguration static class LocalAdapter {
        @Bean @Primary LocalExtractor localExtractor() { return new LocalExtractor(); }
    }
    static class LocalExtractor implements MonthlyRevenueExtractor {
        final AtomicInteger calls = new AtomicInteger();
        @Override public ExtractionResult extract(String source) {
            calls.incrementAndGet();
            com.nurlan.loanassistant.StubSends.send(1, 40L, 12L);
            return new ExtractionResult(null, null, new ExtractionMetadata(OpenAiMonthlyRevenueExtractor.MODEL,
                    "v1", "v1", Duration.ZERO, 1, 40L, 12L));
        }
    }
    @AfterAll static void saveSamples() throws Exception {
        Files.createDirectories(Path.of("target"));
        JSON.writerWithDefaultPrettyPrinter().writeValue(Path.of("target/http-ai-race-samples.json").toFile(), SAMPLES);
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired LocalExtractor extractor;
    @MockitoSpyBean AiExtractionRepository operations;
    @MockitoSpyBean ApplicationRepository applications;
    final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach void resetCalls() { extractor.calls.set(0); }
    @AfterEach void resetSpies() { reset(operations, applications); }

    HttpResponse<String> send(String method, String path, String payload, String key) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).timeout(Duration.ofSeconds(15));
        if (payload != null) b.header("Content-Type", "application/json");
        if (key != null) b.header("Idempotency-Key", key);
        var response = http.send(b.method(method, payload == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(payload)).build(), HttpResponse.BodyHandlers.ofString());
        SAMPLES.add(JSON.createObjectNode().put("method", method.toLowerCase()).put("path", path)
                .put("status", response.statusCode())
                .put("contentType", response.headers().firstValue("content-type").orElse(""))
                .put("location", response.headers().firstValue("location").orElse(""))
                .put("body", response.body()));
        return response;
    }
    JsonNode body(HttpResponse<String> response) throws Exception { return JSON.readTree(response.body()); }
    String create() throws Exception {
        String payload = """
                {"businessName":"Race bakery","industry":"Food","businessAgeMonths":3,
                "requestedAmount":300000,"termMonths":6,"loanPurpose":"Equipment",
                "businessDescription":"No stated revenue"}
                """;
        var created = send("POST", "/api/applications", payload, UUID.randomUUID().toString());
        assertThat(created.statusCode()).isEqualTo(201);
        return body(created).path("id").asText();
    }
    String edit() {
        return """
                {"expectedDataVersion":1,"businessName":"Race bakery","industry":"Food",
                "businessAgeMonths":3,"requestedAmount":300000,"termMonths":6,
                "loanPurpose":"Updated equipment","businessDescription":"No stated revenue"}
                """;
    }
    UUID seedExpired(String id) throws Exception {
        UUID operation = UUID.randomUUID();
        // A separate connection commits the competing transition before the action
        // obtains its application lock. The test uses no clock sleeps or HTTP hook.
        try (var connection = DriverManager.getConnection(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword())) {
            connection.setAutoCommit(false);
            try (var insert = connection.prepareStatement("""
                    INSERT INTO ai_extractions(operation_id,application_id,data_version,idempotency_key,mode,status,
                        accounting_status,reserved_usd,created_at)
                    VALUES (?,?,1,?,'REAL','RUNNING','RESERVED',0.604608,
                        clock_timestamp()-interval '61 seconds')
                    """)) {
                insert.setObject(1, operation); insert.setObject(2, UUID.fromString(id));
                insert.setObject(3, UUID.randomUUID()); insert.executeUpdate();
            }
            try (var update = connection.prepareStatement("UPDATE application_drafts SET ai_status='RUNNING' WHERE id=?")) {
                update.setObject(1, UUID.fromString(id)); update.executeUpdate();
            }
            connection.commit();
        }
        return operation;
    }
    void assertRecovered(String id, List<UUID> old) {
        for (UUID operation : old) {
            assertThat(jdbc.queryForObject("SELECT status FROM ai_extractions WHERE operation_id=?", String.class, operation))
                    .isEqualTo("FAILED");
            assertThat(jdbc.queryForObject("SELECT error_code FROM ai_extractions WHERE operation_id=?", String.class, operation))
                    .isEqualTo("PROCESSING_INTERRUPTED");
            assertThat(jdbc.queryForObject("SELECT accounting_status FROM ai_extractions WHERE operation_id=?", String.class, operation))
                    .isEqualTo("UNKNOWN");
            assertThat(jdbc.queryForObject("SELECT reserved_usd FROM ai_extractions WHERE operation_id=?",
                    java.math.BigDecimal.class, operation)).isEqualByComparingTo("0.604608");
        }
        assertThat(jdbc.queryForObject("SELECT ai_status FROM application_drafts WHERE id=?::uuid", String.class, id))
                .isEqualTo("IDLE");
    }
    void assertRejected(String id, UUID key, List<UUID> old, boolean edit) {
        assertRecovered(id, old);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions WHERE application_id=?::uuid", Integer.class, id))
                .isEqualTo(old.size());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM application_versions WHERE id=?::uuid", Integer.class, id))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COALESCE(sum(reserved_usd),0) FROM ai_extractions WHERE application_id=?::uuid
                """, java.math.BigDecimal.class, id))
                .isEqualByComparingTo(AiExtractionService.RESERVE_USD.multiply(new java.math.BigDecimal(old.size())));
        assertThat(jdbc.queryForObject(edit
                ? "SELECT count(*) FROM application_edit_keys WHERE application_id=?::uuid AND idempotency_key=?"
                : "SELECT count(*) FROM ai_extractions WHERE application_id=?::uuid AND idempotency_key=?",
                Integer.class, id, key)).isZero();
        assertThat(extractor.calls.get()).isZero();
    }
    void assertRetryConflict(HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(body(response).path("code").asText()).isEqualTo("OPERATION_IN_PROGRESS");
        assertThat(body(response).path("fieldErrors").size()).isZero();
        assertThat(body(response).path("message").asText()).containsIgnoringCase("retry");
    }

    @Test void postOnePhaseRaceRecoversThenSucceeds() throws Exception {
        String id = create();
        List<UUID> old = new ArrayList<>();
        AtomicInteger locks = new AtomicInteger();
        doAnswer(call -> {
            if (locks.incrementAndGet() == 2) old.add(seedExpired(id));
            return call.callRealMethod();
        }).when(operations).lockApplication(any(UUID.class));
        var response = send("POST", "/api/applications/" + id + "/ai-extractions",
                "{\"dataVersion\":1}", UUID.randomUUID().toString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        assertThat(body(response).path("status").asText()).isEqualTo("SUCCEEDED");
        assertRecovered(id, old);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions WHERE application_id=?::uuid", Integer.class, id))
                .isEqualTo(2);
        assertThat(extractor.calls.get()).isEqualTo(1);
    }

    @Test void postRepeatedPhaseRaceStopsAfterThreeActions() throws Exception {
        String id = create();
        UUID key = UUID.randomUUID();
        List<UUID> old = new ArrayList<>();
        AtomicInteger locks = new AtomicInteger();
        doAnswer(call -> {
            int n = locks.incrementAndGet();
            if (n == 2 || n == 4 || n == 6) old.add(seedExpired(id));
            return call.callRealMethod();
        }).when(operations).lockApplication(any(UUID.class));
        var response = send("POST", "/api/applications/" + id + "/ai-extractions",
                "{\"dataVersion\":1}", key.toString());
        assertRetryConflict(response);
        assertThat(locks.get()).isEqualTo(7); // preflight + three actions + three recovery commits
        assertThat(old).hasSize(3);
        assertRejected(id, key, old, false);
    }

    @Test void putOnePhaseRaceRecoversThenSucceeds() throws Exception {
        String id = create();
        List<UUID> old = new ArrayList<>();
        AtomicInteger actions = new AtomicInteger();
        doAnswer(call -> {
            if (actions.incrementAndGet() == 1) old.add(seedExpired(id));
            return call.callRealMethod();
        }).when(applications).lock(any(UUID.class));
        var response = send("PUT", "/api/applications/" + id, edit(), UUID.randomUUID().toString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(body(response).path("dataVersion").asInt()).isEqualTo(2);
        assertThat(actions.get()).isEqualTo(2);
        assertRecovered(id, old);
        assertThat(extractor.calls.get()).isZero();
    }

    @Test void putRepeatedPhaseRaceStopsAfterThreeActions() throws Exception {
        String id = create();
        UUID key = UUID.randomUUID();
        List<UUID> old = new ArrayList<>();
        AtomicInteger actions = new AtomicInteger();
        doAnswer(call -> {
            if (actions.incrementAndGet() <= 3) old.add(seedExpired(id));
            return call.callRealMethod();
        }).when(applications).lock(any(UUID.class));
        var response = send("PUT", "/api/applications/" + id, edit(), key.toString());
        assertRetryConflict(response);
        assertThat(actions.get()).isEqualTo(3);
        assertThat(old).hasSize(3);
        assertRejected(id, key, old, true);
    }
}
