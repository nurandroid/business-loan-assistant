package com.nurlan.loanassistant.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterAll;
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
@Import(AiExtractionRealHttpIntegrationTest.LocalAdapter.class)
class AiExtractionRealHttpIntegrationTest {
    @Container static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17.12");
    static final ObjectMapper JSON = new ObjectMapper();
    static final CopyOnWriteArrayList<JsonNode> REQUESTS = new CopyOnWriteArrayList<>();
    static final CopyOnWriteArrayList<ObjectNode> SAMPLES = new CopyOnWriteArrayList<>();
    static final HttpServer STUB = server();
    static final java.util.concurrent.atomic.AtomicInteger FAIL_NEXT = new java.util.concurrent.atomic.AtomicInteger();
    static volatile boolean usage;

    static HttpServer server() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/responses", exchange -> {
                try {
                    REQUESTS.add(JSON.readTree(exchange.getRequestBody()));
                    boolean fail = FAIL_NEXT.getAndUpdate(value -> Math.max(0, value - 1)) > 0;
                    String response = fail ? "{\"error\":{\"message\":\"local stub\",\"type\":\"test\"}}"
                            : success(usage);
                    byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(fail ? 500 : 200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                } finally { exchange.close(); }
            });
            server.start();
            return server;
        } catch (Exception ex) { throw new ExceptionInInitializerError(ex); }
    }
    static String success(boolean usage) throws java.io.IOException {
        String body = OpenAiMonthlyRevenueExtractorTest.response("{\"monthlyRevenueRub\":null,\"evidence\":null}");
        return usage ? body.substring(0, body.length() - 1)
                + ",\"usage\":{\"input_tokens\":40,\"output_tokens\":12,\"total_tokens\":52}}" : body;
    }
    @TestConfiguration static class LocalAdapter {
        @Bean @Primary MonthlyRevenueExtractor localMonthlyRevenueExtractor() {
            return OpenAiMonthlyRevenueExtractor.forLocalTests("http://127.0.0.1:" + STUB.getAddress().getPort() + "/v1",
                    Duration.ofSeconds(2), Duration.ofSeconds(5), okhttp3.EventListener.NONE);
        }
    }
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", DB::getJdbcUrl);
        p.add("spring.datasource.username", DB::getUsername);
        p.add("spring.datasource.password", DB::getPassword);
    }
    @AfterAll static void stop() throws Exception {
        STUB.stop(0);
        Files.createDirectories(Path.of("target"));
        JSON.writerWithDefaultPrettyPrinter().writeValue(Path.of("target/http-ai-real-samples.json").toFile(), SAMPLES);
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    final HttpClient http = HttpClient.newHttpClient();

    HttpResponse<String> send(String method, String path, String body, String key) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).timeout(Duration.ofSeconds(15));
        if (body != null) builder.header("Content-Type", "application/json");
        if (key != null) builder.header("Idempotency-Key", key);
        var response = http.send(builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        SAMPLES.add(JSON.createObjectNode().put("method", method.toLowerCase()).put("path", path)
                .put("status", response.statusCode())
                .put("contentType", response.headers().firstValue("content-type").orElse(""))
                .put("location", response.headers().firstValue("location").orElse(""))
                .put("body", response.body()));
        return response;
    }
    JsonNode body(HttpResponse<String> r) throws Exception { return JSON.readTree(r.body()); }
    String create(String description) throws Exception {
        String payload = JSON.createObjectNode().put("businessName", "Bakery").put("industry", "Food")
                .put("businessAgeMonths", 1).put("requestedAmount", 300000).put("termMonths", 6)
                .put("loanPurpose", "Equipment").put("businessDescription", description).toString();
        var response = send("POST", "/api/applications", payload, UUID.randomUUID().toString());
        assertThat(response.statusCode()).isEqualTo(201);
        return body(response).path("id").asText();
    }

    @Test void adapterUsageAndConservativeUnknownAccounting() throws Exception {
        String id = create("x".repeat(3000));
        String path = "/api/applications/" + id + "/ai-extractions";
        FAIL_NEXT.set(0); usage = true;
        int before = REQUESTS.size();
        var first = send("POST", path, "{\"dataVersion\":1}", UUID.randomUUID().toString());
        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(body(first).path("status").asText()).as(first.body()).isEqualTo("SUCCEEDED");
        assertThat(body(first).path("cost").path("accountingStatus").asText()).isEqualTo("SETTLED");
        assertThat(body(first).path("cost").path("estimatedUsd").decimalValue()).isEqualByComparingTo("0.000084");
        assertThat(REQUESTS).hasSize(before + 1);
        assertThat(REQUESTS.getLast().path("input").asText()).hasSize(3000);

        FAIL_NEXT.set(1); usage = true;
        before = REQUESTS.size();
        var second = send("POST", path, "{\"dataVersion\":1}", UUID.randomUUID().toString());
        assertThat(second.statusCode()).isEqualTo(201);
        assertThat(body(second).path("metadata").path("sends").asInt()).isEqualTo(2);
        assertThat(body(second).path("cost").path("accountingStatus").asText()).isEqualTo("UNKNOWN");
        assertThat(body(second).path("cost").path("estimatedUsd").isNull()).isTrue();
        assertThat(REQUESTS).hasSize(before + 2);
        // Per-send ledger: the failed first send (HTTP 500, no usage) and the known second send are separate rows.
        var rows = jdbc.queryForList("""
                SELECT s.send_no, s.outcome, s.input_tokens, s.output_tokens FROM ai_provider_sends s
                JOIN ai_extractions e USING (operation_id) WHERE e.application_id = ?::uuid
                ORDER BY e.created_at, s.send_no""", id);
        assertThat(rows).hasSize(3);
        assertThat(rows.get(0).get("input_tokens")).isEqualTo(40L);
        assertThat(rows.get(1).get("outcome")).isEqualTo("RESPONDED");
        assertThat(rows.get(1).get("input_tokens")).isNull();
        assertThat(rows.get(2).get("input_tokens")).isEqualTo(40L);
        assertThat(rows.get(2).get("output_tokens")).isEqualTo(12L);
        assertThat(jdbc.queryForObject("SELECT limit_usd FROM ai_budget WHERE id=1", java.math.BigDecimal.class))
                .isEqualByComparingTo("5");
    }

    @Test void budgetRejectionLeavesKeyReusable() throws Exception {
        String id = create("No explicit revenue");
        String path = "/api/applications/" + id + "/ai-extractions";
        String key = UUID.randomUUID().toString();
        jdbc.update("UPDATE ai_budget SET limit_usd = 0.000001 WHERE id=1");
        int before = REQUESTS.size();
        var denied = send("POST", path, "{\"dataVersion\":1}", key);
        assertThat(denied.statusCode()).isEqualTo(409);
        assertThat(body(denied).path("code").asText()).isEqualTo("AI_BUDGET_EXCEEDED");
        assertThat(body(denied).path("fieldErrors").size()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions WHERE application_id=?::uuid", Integer.class, id)).isZero();
        assertThat(REQUESTS).hasSize(before);
        jdbc.update("UPDATE ai_budget SET limit_usd = 5.000000 WHERE id=1");
        FAIL_NEXT.set(0); usage = false;
        var accepted = send("POST", path, "{\"dataVersion\":1}", key);
        assertThat(accepted.statusCode()).isEqualTo(201);
        assertThat(body(accepted).path("cost").path("accountingStatus").asText()).isEqualTo("UNKNOWN");
        assertThat(REQUESTS).hasSize(before + 1);
    }

    @Test void providerFailureIsSavedAndSafe() throws Exception {
        String id = create("No explicit revenue");
        String path = "/api/applications/" + id + "/ai-extractions";
        FAIL_NEXT.set(2);
        int before = REQUESTS.size();
        var failed = send("POST", path, "{\"dataVersion\":1}", UUID.randomUUID().toString());
        assertThat(failed.statusCode()).isEqualTo(201);
        assertThat(body(failed).path("status").asText()).isEqualTo("FAILED");
        assertThat(body(failed).path("error").path("code").asText()).isEqualTo("PROVIDER");
        assertThat(body(failed).path("cost").path("accountingStatus").asText()).isEqualTo("UNKNOWN");
        assertThat(failed.body()).doesNotContain("local stub", OpenAiMonthlyRevenueExtractor.TEST_KEY);
        assertThat(REQUESTS).hasSize(before + 2);
    }

    private UUID seedRunning(String id, boolean expired) {
        UUID operation = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO ai_extractions(operation_id,application_id,data_version,idempotency_key,mode,status,
                    created_at,accounting_status,reserved_usd,pricing_version,input_usd_per_million,
                    output_usd_per_million,model,instruction_version,schema_version,sends)
                VALUES (?,?::uuid,1,?,'REAL','RUNNING',clock_timestamp() -
                    (CASE WHEN ? THEN interval '61 seconds' ELSE interval '0 seconds' END),
                    'RESERVED',0.604608,'gpt-5.4-mini-standard-2026-11-14',0.75,4.50,
                    ?, 'v1','v1',0)
                """, operation, id, UUID.randomUUID(), expired, OpenAiMonthlyRevenueExtractor.MODEL);
        jdbc.update("UPDATE application_drafts SET ai_status='RUNNING' WHERE id=?::uuid", id);
        return operation;
    }

    private void assertRecoveredWithoutNewArtifacts(String id, UUID operation, UUID rejectedKey, boolean edit) {
        assertThat(jdbc.queryForObject("SELECT status FROM ai_extractions WHERE operation_id=?", String.class, operation))
                .isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT error_code FROM ai_extractions WHERE operation_id=?", String.class, operation))
                .isEqualTo("PROCESSING_INTERRUPTED");
        assertThat(jdbc.queryForObject("SELECT accounting_status FROM ai_extractions WHERE operation_id=?", String.class, operation))
                .isEqualTo("UNKNOWN");
        assertThat(jdbc.queryForObject("SELECT reserved_usd FROM ai_extractions WHERE operation_id=?",
                java.math.BigDecimal.class, operation)).isEqualByComparingTo("0.604608");
        assertThat(jdbc.queryForObject("SELECT ai_status FROM application_drafts WHERE id=?::uuid", String.class, id))
                .isEqualTo("IDLE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions WHERE application_id=?::uuid", Integer.class, id))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM application_versions WHERE id=?::uuid", Integer.class, id))
                .isEqualTo(1);
        if (edit) assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM application_edit_keys WHERE application_id=?::uuid AND idempotency_key=?
                """, Integer.class, id, rejectedKey)).isZero();
        else assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM ai_extractions WHERE application_id=?::uuid AND idempotency_key=?
                """, Integer.class, id, rejectedKey)).isZero();
    }

    @Test void expiredRecoveryCommitsBeforeRejectedPutPostAndBudgetCheck() throws Exception {
        int before = REQUESTS.size();
        String putId = create("No explicit revenue");
        UUID putOld = seedRunning(putId, true), putKey = UUID.randomUUID();
        String edit = """
                {"expectedDataVersion":2,"businessName":"Bakery","industry":"Food",
                "businessAgeMonths":1,"requestedAmount":300000,"termMonths":6,
                "loanPurpose":"Equipment","businessDescription":"No explicit revenue"}
                """;
        var stalePut = send("PUT", "/api/applications/" + putId, edit, putKey.toString());
        assertThat(stalePut.statusCode()).isEqualTo(409);
        assertThat(body(stalePut).path("code").asText()).isEqualTo("DATA_VERSION_CONFLICT");
        assertRecoveredWithoutNewArtifacts(putId, putOld, putKey, true);
        assertThat(REQUESTS).hasSize(before);

        String postId = create("No explicit revenue");
        UUID postOld = seedRunning(postId, true), postKey = UUID.randomUUID();
        var stalePost = send("POST", "/api/applications/" + postId + "/ai-extractions",
                "{\"dataVersion\":2}", postKey.toString());
        assertThat(stalePost.statusCode()).isEqualTo(409);
        assertThat(body(stalePost).path("code").asText()).isEqualTo("DATA_VERSION_CONFLICT");
        assertRecoveredWithoutNewArtifacts(postId, postOld, postKey, false);
        assertThat(REQUESTS).hasSize(before);

        String budgetId = create("No explicit revenue");
        UUID budgetOld = seedRunning(budgetId, true), budgetKey = UUID.randomUUID();
        java.math.BigDecimal oldLimit = jdbc.queryForObject("SELECT limit_usd FROM ai_budget WHERE id=1",
                java.math.BigDecimal.class);
        try {
            java.math.BigDecimal used = jdbc.queryForObject("""
                    SELECT COALESCE(sum(CASE WHEN accounting_status='SETTLED' THEN estimated_usd ELSE reserved_usd END),0)
                    FROM ai_extractions WHERE mode='REAL'
                    """, java.math.BigDecimal.class);
            jdbc.update("UPDATE ai_budget SET limit_usd=? WHERE id=1", used);
            var denied = send("POST", "/api/applications/" + budgetId + "/ai-extractions",
                    "{\"dataVersion\":1}", budgetKey.toString());
            assertThat(denied.statusCode()).isEqualTo(409);
            assertThat(body(denied).path("code").asText()).isEqualTo("AI_BUDGET_EXCEEDED");
            assertThat(body(denied).path("fieldErrors").size()).isZero();
            assertRecoveredWithoutNewArtifacts(budgetId, budgetOld, budgetKey, false);
            assertThat(REQUESTS).hasSize(before);
        } finally { jdbc.update("UPDATE ai_budget SET limit_usd=? WHERE id=1", oldLimit); }
    }

    @Test void liveOperationIsNotRecoveredOnRejectedAction() throws Exception {
        String id = create("No explicit revenue");
        UUID operation = seedRunning(id, false);
        int before = REQUESTS.size();
        var stale = send("POST", "/api/applications/" + id + "/ai-extractions",
                "{\"dataVersion\":2}", UUID.randomUUID().toString());
        assertThat(stale.statusCode()).isEqualTo(409);
        assertThat(body(stale).path("code").asText()).isEqualTo("DATA_VERSION_CONFLICT");
        assertThat(jdbc.queryForObject("SELECT status FROM ai_extractions WHERE operation_id=?", String.class, operation))
                .isEqualTo("RUNNING");
        assertThat(jdbc.queryForObject("SELECT accounting_status FROM ai_extractions WHERE operation_id=?", String.class, operation))
                .isEqualTo("RESERVED");
        assertThat(jdbc.queryForObject("SELECT ai_status FROM application_drafts WHERE id=?::uuid", String.class, id))
                .isEqualTo("RUNNING");
        assertThat(REQUESTS).hasSize(before);
    }
}
