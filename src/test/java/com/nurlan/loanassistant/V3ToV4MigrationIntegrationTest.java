package com.nurlan.loanassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.DriverManager;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class V3ToV4MigrationIntegrationTest {
    @Container static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17.12");

    @Test void upgradesPopulatedV3AndPreservesCreateEditResults() throws Exception {
        Flyway.configure().dataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword()).target("3").load().migrate();
        UUID id = UUID.randomUUID(), createKey = UUID.randomUUID(), editKey = UUID.randomUUID();
        try (var connection = DriverManager.getConnection(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword())) {
            connection.setAutoCommit(false);
            try (var insert = connection.prepareStatement("""
                    INSERT INTO application_drafts (id,business_name,industry,business_age_months,requested_amount,
                    term_months,loan_purpose,business_description,created_at)
                    VALUES (?,'Legacy bakery','Food',3,300000.01,6,'Equipment','Выручка пока не указана.',
                    '2026-11-01T01:02:03.123456Z')
                    """)) { insert.setObject(1, id); insert.executeUpdate(); }
            try (var insert = connection.prepareStatement("INSERT INTO application_versions SELECT * FROM application_drafts WHERE id=?")) {
                insert.setObject(1, id); insert.executeUpdate();
            }
            try (var insert = connection.prepareStatement("INSERT INTO application_creation_keys VALUES (?,?,1)")) {
                insert.setObject(1, createKey); insert.setObject(2, id); insert.executeUpdate();
            }
            try (var insert = connection.prepareStatement("INSERT INTO application_edit_keys VALUES (?,?,1,1)")) {
                insert.setObject(1, id); insert.setObject(2, editKey); insert.executeUpdate();
            }
            connection.commit();
        }
        UUID operationKey = UUID.randomUUID();
        String savedOperation;
        try (var context = new SpringApplicationBuilder(BusinessLoanAssistantApplication.class).run(
                "--server.port=0", "--spring.datasource.url=" + DB.getJdbcUrl(),
                "--spring.datasource.username=" + DB.getUsername(), "--spring.datasource.password=" + DB.getPassword())) {
            int port = ((ServletWebServerApplicationContext) context).getWebServer().getPort();
            JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM application_versions WHERE id=?", Integer.class, id)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT limit_usd FROM ai_budget WHERE id=1", java.math.BigDecimal.class))
                    .isEqualByComparingTo("5");
            String body = """
                    {"businessName":"Legacy bakery","industry":"Food","businessAgeMonths":3,
                    "requestedAmount":300000.01,"termMonths":6,"loanPurpose":"Equipment",
                    "businessDescription":"Выручка пока не указана."}
                    """;
            String path = "http://localhost:" + port + "/api/applications";
            HttpClient client = HttpClient.newHttpClient();
            var create = client.send(HttpRequest.newBuilder(URI.create(path)).header("Content-Type", "application/json")
                    .header("Idempotency-Key", createKey.toString()).POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(create.statusCode()).isEqualTo(201);
            var edit = client.send(HttpRequest.newBuilder(URI.create(path + "/" + id)).header("Content-Type", "application/json")
                    .header("Idempotency-Key", editKey.toString()).PUT(HttpRequest.BodyPublishers.ofString(
                            body.replaceFirst("\\{", "{\"expectedDataVersion\":1,"))).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(edit.statusCode()).isEqualTo(200);
            assertThat(new ObjectMapper().readTree(edit.body())).isEqualTo(new ObjectMapper().readTree(create.body()));
            assertThat(jdbc.queryForObject("SELECT ai_status FROM application_drafts WHERE id=?", String.class, id)).isEqualTo("IDLE");
            var operation = client.send(HttpRequest.newBuilder(URI.create(path + "/" + id + "/ai-extractions"))
                    .header("Content-Type", "application/json").header("Idempotency-Key", operationKey.toString())
                    .POST(HttpRequest.BodyPublishers.ofString("{\"dataVersion\":1}")).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(operation.statusCode()).isEqualTo(201);
            assertThat(new ObjectMapper().readTree(operation.body()).path("mode").asText()).isEqualTo("DEMO");
            savedOperation = operation.body();
            // Simulate an uncertain sent request surviving the process restart.
            jdbc.update("""
                    INSERT INTO ai_extractions(operation_id,application_id,data_version,idempotency_key,mode,status,
                        created_at,completed_at,error_code,error_message,accounting_status,reserved_usd,
                        pricing_version,input_usd_per_million,output_usd_per_million)
                    VALUES (?,?,1,?,'REAL','FAILED',clock_timestamp(),clock_timestamp(),
                        'PROCESSING_INTERRUPTED','Processing was interrupted','UNKNOWN',0.604608,
                        'gpt-5.4-mini-standard-2026-11-14',0.75,4.50)
                    """, UUID.randomUUID(), id, UUID.randomUUID());
            jdbc.update("UPDATE ai_budget SET limit_usd=0.604608 WHERE id=1");
        }
        try (var context = new SpringApplicationBuilder(BusinessLoanAssistantApplication.class).run(
                "--server.port=0", "--loan.ai.mode=REAL", "--loan.ai.api-key=",
                "--spring.datasource.url=" + DB.getJdbcUrl(), "--spring.datasource.username=" + DB.getUsername(),
                "--spring.datasource.password=" + DB.getPassword())) {
            int port = ((ServletWebServerApplicationContext) context).getWebServer().getPort();
            JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);
            assertThat(jdbc.queryForObject("SELECT limit_usd FROM ai_budget WHERE id=1", java.math.BigDecimal.class))
                    .isEqualByComparingTo("0.604608");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions WHERE accounting_status='UNKNOWN'",
                    Integer.class)).isEqualTo(1);
            var replay = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                    URI.create("http://localhost:" + port + "/api/applications/" + id + "/ai-extractions"))
                    .header("Content-Type", "application/json").header("Idempotency-Key", operationKey.toString())
                    .POST(HttpRequest.BodyPublishers.ofString("{\"dataVersion\":1}")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(replay.statusCode()).isEqualTo(201);
            assertThat(replay.body()).isEqualTo(savedOperation);
            var denied = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                    URI.create("http://localhost:" + port + "/api/applications/" + id + "/ai-extractions"))
                    .header("Content-Type", "application/json").header("Idempotency-Key", UUID.randomUUID().toString())
                    .POST(HttpRequest.BodyPublishers.ofString("{\"dataVersion\":1}")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(denied.statusCode()).isEqualTo(409);
            assertThat(new ObjectMapper().readTree(denied.body()).path("code").asText())
                    .isEqualTo("AI_BUDGET_EXCEEDED");
        }
    }
}
