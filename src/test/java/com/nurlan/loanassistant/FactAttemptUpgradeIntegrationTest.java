package com.nurlan.loanassistant;

import java.net.URI;
import java.net.http.*;
import java.nio.file.Path;
import java.util.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.*;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class FactAttemptUpgradeIntegrationTest {
    @Container static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17.12");
    static final List<ObjectNode> SAMPLES = new ArrayList<>();
    final HttpClient client = HttpClient.newHttpClient();
    int port;
    ConfigurableApplicationContext start(String... extra) {
        var args = new ArrayList<>(List.of("--server.port=0", "--loan.ai.mode=DEMO", "--loan.ai.api-key=fictional-task012-key",
                "--spring.datasource.url=" + DB.getJdbcUrl(), "--spring.datasource.username=" + DB.getUsername(),
                "--spring.datasource.password=" + DB.getPassword()));
        for (String arg : extra) {
            String prefix = arg.substring(0, arg.indexOf('=') + 1);
            args.removeIf(a -> a.startsWith(prefix));
            args.add(arg);
        }
        var ctx = new SpringApplicationBuilder(BusinessLoanAssistantApplication.class).run(args.toArray(String[]::new));
        port = ((ServletWebServerApplicationContext) ctx).getWebServer().getPort();
        return ctx;
    }
    HttpResponse<String> send(String method, String path, String body, String key) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (body != null) b.header("Content-Type", "application/json");
        if (key != null) b.header("Idempotency-Key", key);
        var r = client.send(b.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        FactAttemptHttpIntegrationTest.capture(SAMPLES, method, path, r);
        return r;
    }
    String location(HttpResponse<String> r) { return r.headers().firstValue("location").orElseThrow(); }
    @AfterAll static void captures() throws Exception {
        FactAttemptHttpIntegrationTest.JSON.writerWithDefaultPrettyPrinter()
                .writeValue(Path.of("target/http-fact-upgrade-samples.json").toFile(), SAMPLES);
    }
    @Test void populatedV4UpgradeAndContextRestartPreserveHistoryAndExactReplays() throws Exception {
        String createKey = UUID.randomUUID().toString(), editKey = UUID.randomUUID().toString(),
                monthlyKey = UUID.randomUUID().toString(), attemptKey = UUID.randomUUID().toString();
        String raw = FactAttemptHttpIntegrationTest.draft().toString();
        String editBody = FactAttemptHttpIntegrationTest.draft().put("expectedDataVersion", 1).put("industry", "Food").toString();
        String path, monthlyPath;
        HttpResponse<String> created, edited, monthly, attempt;
        List<Map<String,Object>> oldVersions, oldMonthly, oldCreateKeys, oldEditKeys;
        try (var ctx = start("--spring.flyway.target=4")) {
            JdbcTemplate jdbc = ctx.getBean(JdbcTemplate.class);
            assertThat(jdbc.queryForObject("SELECT max(version::int) FROM flyway_schema_history", Integer.class)).isEqualTo(4);
            created = send("POST", "/api/applications", raw, createKey); assertThat(created.statusCode()).isEqualTo(201);
            path = location(created);
            edited = send("PUT", path, editBody, editKey); assertThat(edited.statusCode()).isEqualTo(200);
            // Populate a second immutable version using V4 SQL, without executing V5 application writes.
            new org.springframework.transaction.support.TransactionTemplate(ctx.getBean(org.springframework.transaction.PlatformTransactionManager.class))
                    .executeWithoutResult(tx -> {
                        UUID id = UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
                        jdbc.update("UPDATE application_drafts SET data_version=2, industry='Legacy second version' WHERE id=?", id);
                        jdbc.update("INSERT INTO application_versions SELECT * FROM application_drafts WHERE id=?", id);
                    });
            monthly = send("POST", path + "/ai-extractions", "{\"dataVersion\":2}", monthlyKey);
            assertThat(monthly.statusCode()).isEqualTo(201); monthlyPath = location(monthly);
            assertThat(FactAttemptHttpIntegrationTest.JSON.readTree(monthly.body()).path("status").asText()).isEqualTo("SUCCEEDED");
            oldVersions = jdbc.queryForList("SELECT * FROM application_versions ORDER BY data_version");
            oldMonthly = jdbc.queryForList("SELECT * FROM ai_extractions");
            oldCreateKeys = jdbc.queryForList("SELECT * FROM application_creation_keys");
            oldEditKeys = jdbc.queryForList("SELECT * FROM application_edit_keys");
        }
        try (var ctx = start()) {
            var jdbc = ctx.getBean(JdbcTemplate.class);
            assertThat(jdbc.queryForObject("SELECT max(version::int) FROM flyway_schema_history", Integer.class)).isEqualTo(5);
            assertThat(jdbc.queryForList("SELECT * FROM application_versions ORDER BY data_version")).isEqualTo(oldVersions);
            assertThat(jdbc.queryForList("SELECT * FROM ai_extractions")).isEqualTo(oldMonthly);
            assertThat(jdbc.queryForList("SELECT * FROM application_creation_keys")).isEqualTo(oldCreateKeys);
            assertThat(jdbc.queryForList("SELECT * FROM application_edit_keys")).isEqualTo(oldEditKeys);
            same(created, send("POST", "/api/applications", raw, createKey));
            same(edited, send("PUT", path, editBody, editKey));
            same(monthly, send("POST", path + "/ai-extractions", "{\"dataVersion\":2}", monthlyKey));
            assertThat(send("GET", monthlyPath, null, null).body()).isEqualTo(monthly.body());
            assertThat(send("GET", path + "/versions/1", null, null).body()).isEqualTo(created.body());
            var current = FactAttemptHttpIntegrationTest.JSON.readTree(send("GET", path, null, null).body());
            assertThat(current.path("dataVersion").asInt()).isEqualTo(2);
            assertThat(current.path("industry").asText()).isEqualTo("Legacy second version");
            assertThat(send("GET", path + "/fact-attempts", null, null).body()).isEqualTo("[]");
            attempt = send("POST", path + "/fact-attempts", "{\"dataVersion\":2}", attemptKey);
            assertThat(attempt.statusCode()).isEqualTo(201);
            assertThat(send("POST", path + "/fact-attempts", "{\"dataVersion\":2}", UUID.randomUUID().toString()).statusCode()).isEqualTo(201);
            var update = FactAttemptHttpIntegrationTest.draft().put("expectedDataVersion", 2).put("industry", "Latest").toString();
            assertThat(send("PUT", path, update, UUID.randomUUID().toString()).statusCode()).isEqualTo(200);
        }
        // New Spring context, new services, repositories and datasource on the retained PostgreSQL database.
        try (var ctx = start("--loan.ai.mode=REAL")) {
            var current = send("GET", location(attempt), null, null);
            assertThat(FactAttemptHttpIntegrationTest.JSON.readTree(current.body()).path("state").asText()).isEqualTo("SUPERSEDED");
            var all = FactAttemptHttpIntegrationTest.JSON.readTree(send("GET", path + "/fact-attempts", null, null).body());
            assertThat(all.size()).isEqualTo(2);
            for (var a : all) assertThat(a.path("state").asText()).isEqualTo("SUPERSEDED");
            same(attempt, send("POST", path + "/fact-attempts", "{\"dataVersion\":2}", attemptKey));
            same(created, send("POST", "/api/applications", raw, createKey));
            same(edited, send("PUT", path, editBody, editKey));
            same(monthly, send("POST", path + "/ai-extractions", "{\"dataVersion\":2}", monthlyKey));
            assertThat(send("GET", location(attempt), null, null).body()).isEqualTo(current.body());
            assertThat(ctx.getBean(JdbcTemplate.class).queryForObject("SELECT count(*) FROM ai_extractions", Integer.class)).isEqualTo(1);
        }
    }
    void same(HttpResponse<String> a, HttpResponse<String> b) {
        assertThat(b.statusCode()).isEqualTo(a.statusCode()); assertThat(b.body()).isEqualTo(a.body());
        assertThat(b.headers().firstValue("location")).isEqualTo(a.headers().firstValue("location"));
    }
}
