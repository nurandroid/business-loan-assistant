package com.nurlan.loanassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.*;

@Testcontainers
class DraftVersionMigrationIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17.12");

    @Test
    void upgradesPopulatedV2AndPreservesOriginalCreationReplay() throws Exception {
        Flyway.configure().dataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword())
                .target("2").load().migrate();
        UUID id = UUID.randomUUID(), key = UUID.randomUUID();
        try (var connection = DriverManager.getConnection(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword())) {
            connection.setAutoCommit(false);
            try (var insert = connection.prepareStatement("""
                    INSERT INTO application_drafts
                    (id, business_name, industry, business_age_months, requested_amount,
                    term_months, loan_purpose, business_description, created_at)
                    VALUES (?, 'Original 😀', 'Industry', 17, 300000.01, 12,
                    'Equipment', E'Exact\ntext', '2026-11-01T01:02:03.123456Z')
                    """)) {
                insert.setObject(1, id);
                insert.executeUpdate();
            }
            try (var insert = connection.prepareStatement("INSERT INTO application_creation_keys VALUES (?, ?)")) {
                insert.setObject(1, key); insert.setObject(2, id); insert.executeUpdate();
            }
            connection.commit();
        }
        try (var context = new SpringApplicationBuilder(BusinessLoanAssistantApplication.class).run(
                "--server.port=0", "--spring.datasource.url=" + DB.getJdbcUrl(),
                "--spring.datasource.username=" + DB.getUsername(), "--spring.datasource.password=" + DB.getPassword())) {
            int port = ((ServletWebServerApplicationContext) context).getWebServer().getPort();
            JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM application_drafts d JOIN application_versions v
                    ON d.id = v.id WHERE to_jsonb(d) = to_jsonb(v)
                    """, Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT idempotency_key FROM application_creation_keys", UUID.class)).isEqualTo(key);
            String original = """
                    {"businessName":"Original 😀","industry":"Industry","businessAgeMonths":17,
                    "requestedAmount":300000.0100,"termMonths":12,"loanPurpose":"Equipment","businessDescription":"Exact\ntext"}
                    """;
            // Keep a literal JSON escape rather than an actual newline inside a string.
            original = original.replace("Exact\ntext", "Exact\\ntext");
            var client = HttpClient.newHttpClient();
            String base = "http://localhost:" + port + "/api/applications";
            var before = client.send(HttpRequest.newBuilder(URI.create(base)).timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "application/json").header("Idempotency-Key", key.toString())
                    .POST(HttpRequest.BodyPublishers.ofString(original)).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(before.statusCode()).isEqualTo(201);
            assertThat(new ObjectMapper().readTree(before.body()).path("createdAt").asText())
                    .isEqualTo("2026-11-01T01:02:03.123456Z");
            String edit = original.replace("Original 😀", "Changed").replace("{", "{\"expectedDataVersion\":1,");
            var changed = client.send(HttpRequest.newBuilder(URI.create(base + "/" + id))
                    .header("Content-Type", "application/json").header("Idempotency-Key", key.toString())
                    .PUT(HttpRequest.BodyPublishers.ofString(edit)).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(changed.statusCode()).isEqualTo(200);
            var after = client.send(HttpRequest.newBuilder(URI.create(base))
                    .header("Content-Type", "application/json").header("Idempotency-Key", key.toString())
                    .POST(HttpRequest.BodyPublishers.ofString(original)).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(after.statusCode()).isEqualTo(201);
            assertThat(after.body()).isEqualTo(before.body());
            var historical = client.send(HttpRequest.newBuilder(URI.create(base + "/" + id + "/versions/1")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(historical.body()).isEqualTo(before.body());
            assertThatThrownBy(() -> jdbc.update("UPDATE application_versions SET industry = 'Oops' WHERE id = ?", id))
                    .hasMessageContaining("immutable");
        }
    }
}
