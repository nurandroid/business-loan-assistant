package com.nurlan.loanassistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.List;
import java.nio.file.Files;
import java.nio.file.Path;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class AiExtractionHttpIntegrationTest {
    @Container static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17.12");
    static final List<ObjectNode> SAMPLES = new CopyOnWriteArrayList<>();
    @AfterAll static void saveSamples() throws Exception {
        Files.createDirectories(Path.of("target"));
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(Path.of("target/http-ai-samples.json").toFile(), SAMPLES);
    }
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", DB::getJdbcUrl);
        p.add("spring.datasource.username", DB::getUsername);
        p.add("spring.datasource.password", DB::getPassword);
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper json = new ObjectMapper();

    private HttpResponse<String> send(String method, String path, String body, String key) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).timeout(Duration.ofSeconds(10));
        if (body != null) b.header("Content-Type", "application/json");
        if (key != null) b.header("Idempotency-Key", key);
        var response = http.send(b.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        ObjectNode sample = json.createObjectNode();
        sample.put("method", method.toLowerCase()).put("path", path).put("status", response.statusCode())
                .put("contentType", response.headers().firstValue("content-type").orElse(""))
                .put("location", response.headers().firstValue("location").orElse(""))
                .put("body", response.body());
        SAMPLES.add(sample);
        return response;
    }
    private JsonNode body(HttpResponse<String> r) throws Exception { return json.readTree(r.body()); }
    private String create(String description) throws Exception {
        String request = json.createObjectNode().put("businessName", "Bakery").put("industry", "Food")
                .put("businessAgeMonths", 1).put("requestedAmount", 300000).put("termMonths", 6)
                .put("loanPurpose", "Equipment").put("businessDescription", description).toString();
        var response = send("POST", "/api/applications", request, UUID.randomUUID().toString());
        assertThat(response.statusCode()).isEqualTo(201);
        return body(response).path("id").asText();
    }

    @Test void demoSuccessReplayAndSavedSnapshots() throws Exception {
        String id = create("Месячная выручка — 900000 рублей. Расходы — 600000 рублей");
        String path = "/api/applications/" + id;
        String key = UUID.randomUUID().toString();
        var first = send("POST", path + "/ai-extractions", "{\"dataVersion\":1}", key);
        assertThat(first.statusCode()).isEqualTo(201);
        JsonNode op = body(first);
        assertThat(op.path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(op.path("mode").asText()).isEqualTo("DEMO");
        assertThat(op.path("result").path("monthlyRevenueRub").decimalValue()).isEqualByComparingTo("900000");
        assertThat(op.path("cost").path("accountingStatus").asText()).isEqualTo("NOT_APPLICABLE");
        assertThat(body(send("GET", first.headers().firstValue("Location").orElseThrow(), null, null))).isEqualTo(op);
        assertThat(body(send("POST", path + "/ai-extractions", "{\"dataVersion\":1}", key))).isEqualTo(op);
        assertThat(body(send("GET", path + "/versions/1", null, null)).path("aiStatus").asText()).isEqualTo("IDLE");
        assertThat(body(send("GET", path, null, null)).path("aiStatus").asText()).isEqualTo("IDLE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions WHERE application_id = ?::uuid", Integer.class, id)).isEqualTo(1);
        String edit = """
                {"expectedDataVersion":1,"businessName":"Bakery","industry":"Food",
                "businessAgeMonths":1,"requestedAmount":300000,"termMonths":6,
                "loanPurpose":"Updated equipment",
                "businessDescription":"Месячная выручка — 900000 рублей. Расходы — 600000 рублей"}
                """;
        assertThat(send("PUT", path, edit, UUID.randomUUID().toString()).statusCode()).isEqualTo(200);
        assertThat(body(send("POST", path + "/ai-extractions", "{\"dataVersion\":1}", key))).isEqualTo(op);
        assertThat(body(send("POST", path + "/ai-extractions", "{\"dataVersion\":1}",
                UUID.randomUUID().toString())).path("code").asText()).isEqualTo("DATA_VERSION_CONFLICT");
    }

    @Test void unsupportedInputAndExpiredSameKeyPost() throws Exception {
        String id = create("Выручка пока не указана.");
        String path = "/api/applications/" + id + "/ai-extractions";
        var unknown = send("POST", path, "{\"dataVersion\":1}", UUID.randomUUID().toString());
        assertThat(body(unknown).path("result").path("monthlyRevenueRub").isNull()).isTrue();
        String key = UUID.randomUUID().toString();
        // A committed RUNNING row simulates a process crash between reservation and finalization.
        UUID operation = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO ai_extractions(operation_id,application_id,data_version,idempotency_key,mode,status,
                    accounting_status,created_at) VALUES (?,?::uuid,1,?,'DEMO','RUNNING','NOT_APPLICABLE',clock_timestamp())
                """, operation, id, UUID.fromString(key));
        jdbc.update("UPDATE application_drafts SET ai_status='RUNNING' WHERE id=?::uuid", id);
        assertThat(body(send("GET", "/api/applications/" + id, null, null)).path("aiStatus").asText()).isEqualTo("RUNNING");
        assertThat(body(send("GET", "/api/applications/" + id + "/versions/1", null, null))
                .path("aiStatus").asText()).isEqualTo("IDLE");
        var active = send("POST", path, "{\"dataVersion\":1}", key);
        assertThat(active.statusCode()).isEqualTo(202);
        assertThat(body(active).path("operationId").asText()).isEqualTo(operation.toString());
        assertThat(body(send("POST", path, "{\"dataVersion\":2}", key)).path("code").asText())
                .isEqualTo("IDEMPOTENCY_KEY_CONFLICT");
        jdbc.update("UPDATE ai_extractions SET created_at=clock_timestamp()-interval '61 seconds' WHERE operation_id=?", operation);
        var recovered = send("POST", path, "{\"dataVersion\":1}", key);
        assertThat(recovered.statusCode()).isEqualTo(201);
        assertThat(body(recovered).path("error").path("code").asText()).isEqualTo("PROCESSING_INTERRUPTED");
        assertThat(body(send("GET", "/api/applications/" + id, null, null)).path("aiStatus").asText()).isEqualTo("IDLE");
    }

    @Test void invalidBodyPrecedesKeyReplayAndDemoFailureIsSafe() throws Exception {
        String id = create("Unsupported narrative");
        String path = "/api/applications/" + id + "/ai-extractions";
        String key = UUID.randomUUID().toString();
        var failed = send("POST", path, "{\"dataVersion\":1}", key);
        assertThat(failed.statusCode()).isEqualTo(201);
        assertThat(body(failed).path("status").asText()).isEqualTo("FAILED");
        assertThat(body(failed).path("error").path("code").asText()).isEqualTo("DEMO_UNSUPPORTED_INPUT");
        assertThat(body(send("POST", path, "{\"dataVersion\":2147483648}", key)).path("code").asText())
                .isEqualTo("VALIDATION_FAILED");
        assertThat(body(send("POST", path, "{\"dataVersion\":1,\"mode\":\"REAL\"}", key)).path("code").asText())
                .isEqualTo("INVALID_REQUEST");
        assertThat(body(send("POST", path, "{\"dataVersion\":1,\"dataVersion\":1}", key)).path("code").asText())
                .isEqualTo("INVALID_REQUEST");
        assertThat(body(send("POST", path, "{\"dataVersion\":2}", key)).path("code").asText())
                .isEqualTo("IDEMPOTENCY_KEY_CONFLICT");
    }

    private UUID expiredOperation(String id) {
        UUID operation = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO ai_extractions(operation_id,application_id,data_version,idempotency_key,mode,status,
                    accounting_status,created_at)
                VALUES (?,?::uuid,1,?,'DEMO','RUNNING','NOT_APPLICABLE',clock_timestamp()-interval '61 seconds')
                """, operation, id, UUID.randomUUID());
        jdbc.update("UPDATE application_drafts SET ai_status='RUNNING' WHERE id=?::uuid", id);
        return operation;
    }

    @Test void getEditAndNewLaunchEachRecoverExpiredWork() throws Exception {
        String getId = create("Выручка пока не указана.");
        UUID getOp = expiredOperation(getId);
        assertThat(body(send("GET", "/api/applications/" + getId + "/ai-extractions/" + getOp, null, null))
                .path("error").path("code").asText()).isEqualTo("PROCESSING_INTERRUPTED");

        String editId = create("Выручка пока не указана.");
        expiredOperation(editId);
        String edit = """
                {"expectedDataVersion":1,"businessName":"Bakery","industry":"Food",
                "businessAgeMonths":1,"requestedAmount":300000,"termMonths":6,
                "loanPurpose":"Equipment","businessDescription":"Выручка пока не указана."}
                """;
        var edited = send("PUT", "/api/applications/" + editId, edit, UUID.randomUUID().toString());
        assertThat(edited.statusCode()).isEqualTo(200);
        assertThat(body(edited).path("aiStatus").asText()).isEqualTo("IDLE");

        String newId = create("Выручка пока не указана.");
        UUID old = expiredOperation(newId);
        var launched = send("POST", "/api/applications/" + newId + "/ai-extractions",
                "{\"dataVersion\":1}", UUID.randomUUID().toString());
        assertThat(launched.statusCode()).isEqualTo(201);
        assertThat(body(launched).path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(body(send("GET", "/api/applications/" + newId + "/ai-extractions/" + old, null, null))
                .path("error").path("code").asText()).isEqualTo("PROCESSING_INTERRUPTED");
    }
}
