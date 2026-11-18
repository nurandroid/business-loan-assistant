package com.nurlan.loanassistant.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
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
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "loan.ai.mode=REAL")
@Testcontainers
@Import(AiExtractionConcurrencyIntegrationTest.ControlledAdapter.class)
class AiExtractionConcurrencyIntegrationTest {
    @Container static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17.12");
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", DB::getJdbcUrl);
        p.add("spring.datasource.username", DB::getUsername);
        p.add("spring.datasource.password", DB::getPassword);
    }
    @TestConfiguration static class ControlledAdapter {
        @Bean @Primary ControlledExtractor controlledExtractor() { return new ControlledExtractor(); }
    }
    static class ControlledExtractor implements MonthlyRevenueExtractor {
        final BlockingQueue<CountDownLatch> gates = new LinkedBlockingQueue<>();
        final BlockingQueue<Integer> arrived = new LinkedBlockingQueue<>();
        final AtomicInteger calls = new AtomicInteger();
        @Override public ExtractionResult extract(String source) {
            arrived.add(calls.incrementAndGet());
            try {
                CountDownLatch gate = gates.poll(5, TimeUnit.SECONDS);
                if (gate == null || !gate.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Missing test gate");
            } catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new IllegalStateException(ex); }
            com.nurlan.loanassistant.StubSends.send(1, 40L, 12L);
            return new ExtractionResult(null, null, new ExtractionMetadata(OpenAiMonthlyRevenueExtractor.MODEL,
                    "v1", "v1", Duration.ofMillis(1), 1, 40L, 12L));
        }
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired ControlledExtractor extractor;
    final ObjectMapper json = new ObjectMapper();
    final HttpClient http = HttpClient.newHttpClient();

    HttpResponse<String> send(String method, String path, String payload, String key) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).timeout(Duration.ofSeconds(15));
        if (payload != null) b.header("Content-Type", "application/json");
        if (key != null) b.header("Idempotency-Key", key);
        return http.send(b.method(method, payload == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(payload)).build(), HttpResponse.BodyHandlers.ofString());
    }
    JsonNode body(HttpResponse<String> r) throws Exception { return json.readTree(r.body()); }
    String create() throws Exception {
        String payload = """
                {"businessName":"Test bakery","industry":"Food","businessAgeMonths":3,
                "requestedAmount":300000,"termMonths":6,"loanPurpose":"Equipment",
                "businessDescription":"No stated revenue"}
                """;
        var r = send("POST", "/api/applications", payload, UUID.randomUUID().toString());
        assertThat(r.statusCode()).isEqualTo(201);
        return body(r).path("id").asText();
    }
    void waitForCalls(int n) throws Exception {
        assertThat(extractor.arrived.poll(5, TimeUnit.SECONDS)).isEqualTo(n);
    }

    @Test void lateCompletionCannotAlterNewRunAndEditIsBlocked() throws Exception {
        String id = create();
        String path = "/api/applications/" + id;
        jdbc.update("UPDATE ai_budget SET limit_usd=1.209216 WHERE id=1");
        CountDownLatch firstGate = new CountDownLatch(1), secondGate = new CountDownLatch(1);
        extractor.gates.add(firstGate); extractor.gates.add(secondGate);
        String key = UUID.randomUUID().toString();
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<HttpResponse<String>> first = workers.submit(() -> send("POST", path + "/ai-extractions",
                    "{\"dataVersion\":1}", key));
            waitForCalls(1);
            assertThat(body(send("GET", path, null, null)).path("aiStatus").asText()).isEqualTo("RUNNING");
            assertThat(body(send("GET", path + "/versions/1", null, null)).path("aiStatus").asText()).isEqualTo("IDLE");
            assertThat(send("POST", path + "/ai-extractions", "{\"dataVersion\":1}", key).statusCode()).isEqualTo(202);
            assertThat(body(send("POST", path + "/ai-extractions", "{\"dataVersion\":1}", UUID.randomUUID().toString()))
                    .path("code").asText()).isEqualTo("OPERATION_IN_PROGRESS");
            String edit = """
                    {"expectedDataVersion":1,"businessName":"Test bakery","industry":"Food",
                    "businessAgeMonths":3,"requestedAmount":300000,"termMonths":6,
                    "loanPurpose":"Equipment","businessDescription":"No stated revenue"}
                    """;
            assertThat(body(send("PUT", path, edit, UUID.randomUUID().toString())).path("code").asText())
                    .isEqualTo("INVALID_APPLICATION_STATE");
            UUID oldOperation = jdbc.queryForObject("SELECT operation_id FROM ai_extractions WHERE application_id=?::uuid", UUID.class, id);
            jdbc.update("UPDATE ai_extractions SET created_at=clock_timestamp()-interval '61 seconds' WHERE operation_id=?", oldOperation);
            assertThat(body(send("POST", path + "/ai-extractions", "{\"dataVersion\":1}", key))
                    .path("error").path("code").asText()).isEqualTo("PROCESSING_INTERRUPTED");
            Future<HttpResponse<String>> second = workers.submit(() -> send("POST", path + "/ai-extractions",
                    "{\"dataVersion\":1}", UUID.randomUUID().toString()));
            waitForCalls(2);
            firstGate.countDown();
            assertThat(body(first.get(5, TimeUnit.SECONDS)).path("error").path("code").asText())
                    .isEqualTo("PROCESSING_INTERRUPTED");
            assertThat(body(send("GET", path, null, null)).path("aiStatus").asText()).isEqualTo("RUNNING");
            assertThat(jdbc.queryForObject("SELECT accounting_status FROM ai_extractions WHERE operation_id=?", String.class, oldOperation))
                    .isEqualTo("UNKNOWN");
            secondGate.countDown();
            assertThat(body(second.get(5, TimeUnit.SECONDS)).path("status").asText()).isEqualTo("SUCCEEDED");
        } finally { firstGate.countDown(); secondGate.countDown(); }
    }

    @Test void differentApplicationsCannotReserveLastBudgetTwice() throws Exception {
        String firstId = create(), secondId = create();
        String firstPath = "/api/applications/" + firstId + "/ai-extractions";
        String secondPath = "/api/applications/" + secondId + "/ai-extractions";
        java.math.BigDecimal used = jdbc.queryForObject("""
                SELECT COALESCE(sum(CASE WHEN accounting_status='SETTLED' THEN estimated_usd ELSE reserved_usd END),0)
                FROM ai_extractions WHERE mode='REAL'
                """, java.math.BigDecimal.class);
        jdbc.update("UPDATE ai_budget SET limit_usd=? WHERE id=1",
                used.add(AiExtractionService.RESERVE_USD).add(new java.math.BigDecimal("0.000084")));
        CountDownLatch firstGate = new CountDownLatch(1), secondGate = new CountDownLatch(1);
        extractor.gates.add(firstGate); extractor.gates.add(secondGate);
        String secondKey = UUID.randomUUID().toString();
        int expectedCall = extractor.calls.get() + 1;
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<HttpResponse<String>> first = workers.submit(() -> send("POST", firstPath,
                    "{\"dataVersion\":1}", UUID.randomUUID().toString()));
            waitForCalls(expectedCall);
            var denied = send("POST", secondPath, "{\"dataVersion\":1}", secondKey);
            assertThat(denied.statusCode()).isEqualTo(409);
            assertThat(body(denied).path("code").asText()).isEqualTo("AI_BUDGET_EXCEEDED");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions WHERE application_id=?::uuid",
                    Integer.class, secondId)).isZero();
            assertThat(extractor.calls.get()).isEqualTo(expectedCall);
            firstGate.countDown();
            var firstResult = first.get(5, TimeUnit.SECONDS);
            assertThat(firstResult.statusCode()).isEqualTo(201);
            assertThat(body(firstResult).path("cost").path("accountingStatus").asText())
                    .as(firstResult.body()).isEqualTo("SETTLED");
            Future<HttpResponse<String>> reused = workers.submit(() -> send("POST", secondPath,
                    "{\"dataVersion\":1}", secondKey));
            secondGate.countDown();
            var accepted = reused.get(5, TimeUnit.SECONDS);
            assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(201);
            waitForCalls(expectedCall + 1);
        } finally { firstGate.countDown(); secondGate.countDown(); }
    }
}
