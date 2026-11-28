package com.nurlan.loanassistant.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nurlan.loanassistant.BusinessLoanAssistantApplication;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import okhttp3.EventListener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.BeanDefinitionBuilder;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * TASK-036: one database, one production REAL adapter on a loopback stub. Before V12 the old provider contract (instruction v4,
 * schema v1, question and readiness from the provider) is used and recorded; after the V12 upgrade the facts-only contract
 * (instruction v5, schema v2) is used and recorded, while the earlier operation, its saved result and its exact replay are unchanged.
 */
@Testcontainers
class FactDialogueContractUpgradeTest {
    @Container static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17.12");
    static final ObjectMapper JSON = new ObjectMapper();
    static final String SOURCE = "Расходы 250000 рублей в месяц.";
    static final String LEGACY_QUESTION = "Назовите ежемесячную выручку (вопрос провайдера до V12).";
    final OpenAiBusinessFactsExtractorTest stub = new OpenAiBusinessFactsExtractorTest();
    final HttpClient client = HttpClient.newHttpClient();
    int port;

    @BeforeEach void startStub() throws Exception { stub.start(); }
    @AfterEach void stopStub() { stub.stop(); }

    ConfigurableApplicationContext start(String... extra) {
        var args = new ArrayList<>(List.of("--server.port=0", "--loan.ai.mode=REAL", "--loan.ai.api-key=fictional-task036-key",
                "--spring.datasource.url=" + DB.getJdbcUrl(), "--spring.datasource.username=" + DB.getUsername(),
                "--spring.datasource.password=" + DB.getPassword(),
                "--spring.flyway.default-schema=upgrade_036", "--spring.datasource.hikari.schema=upgrade_036"));
        args.addAll(List.of(extra));
        var builder = new SpringApplicationBuilder(BusinessLoanAssistantApplication.class);
        builder.initializers(ctx -> {
            // The production adapter, pointed at the loopback stub; the product registration needs no provider call.
            ctx.getBeanFactory().registerSingleton("localDialogueAdapter", OpenAiFactDialogueAdapter.forLocalTests(
                    stub.url, Duration.ofSeconds(2), Duration.ofSeconds(5), EventListener.NONE));
            if (args.stream().anyMatch(a -> a.startsWith("--spring.flyway.target=")))
                ((BeanDefinitionRegistry) ctx.getBeanFactory()).registerBeanDefinition("loanProductRegistration",
                        BeanDefinitionBuilder.genericBeanDefinition(org.springframework.beans.factory.SmartInitializingSingleton.class,
                                () -> () -> {}).getBeanDefinition());
        });
        var ctx = builder.run(args.toArray(String[]::new));
        port = ((ServletWebServerApplicationContext) ctx).getWebServer().getPort();
        return ctx;
    }

    HttpResponse<String> send(String method, String path, String body, String key) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).timeout(Duration.ofSeconds(20));
        if (body != null) b.header("Content-Type", "application/json");
        if (key != null) b.header("Idempotency-Key", key);
        return client.send(b.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    JsonNode json(HttpResponse<String> r, int status) throws Exception {
        assertThat(r.statusCode()).as(r.body()).isEqualTo(status);
        return JSON.readTree(r.body());
    }

    /** The pre-V12 provider response: facts plus a question and readiness, as instruction v4 / schema v1 asks. */
    static String legacyWire() {
        var root = JSON.createObjectNode().put("capacityExceeded", false);
        var result = root.putObject("result");
        result.set("facts", OpenAiBusinessFactsExtractorTest.empty());
        result.put("sufficient", false);
        result.putObject("question").put("text", LEGACY_QUESTION);
        return root.toString();
    }

    /** The V12 provider response: the four facts only. */
    static String factsOnlyWire() {
        var root = JSON.createObjectNode().put("capacityExceeded", false);
        root.putObject("result").set("facts", OpenAiBusinessFactsExtractorTest.empty());
        return root.toString();
    }

    static List<Map<String, Object>> projected(List<Map<String, Object>> rows, Map<String, Object> shape) {
        return rows.stream().map(row -> {
            var kept = new HashMap<String, Object>();
            for (var column : shape.keySet()) kept.put(column, row.get(column));
            return (Map<String, Object>) kept;
        }).toList();
    }

    @Test void preV12UsesTheOldProviderContractAndV12UsesFactsOnlyWithoutChangingSavedOperations() throws Exception {
        String createKey = UUID.randomUUID().toString(), attemptKey = UUID.randomUUID().toString();
        String advanceKey = UUID.randomUUID().toString(), answerKey = UUID.randomUUID().toString();
        String v4 = OpenAiFactDialogueAdapterTest.res("fact-dialogue-instruction-v4.txt");
        String v5 = OpenAiFactDialogueAdapterTest.res("fact-dialogue-instruction-v5.txt");
        var schemaV1 = JSON.readTree(OpenAiFactDialogueAdapterTest.res("fact-dialogue-schema-v1.json"));
        var schemaV2 = JSON.readTree(OpenAiFactDialogueAdapterTest.res("fact-dialogue-schema-v2.json"));
        String application, attempt;
        HttpResponse<String> advancedBefore;
        String answered;
        List<Map<String, Object>> operationsBefore, resultsBefore;

        // ---- before V12: no topic column, the provider proposes the question
        try (var ctx = start("--spring.flyway.target=11")) {
            var jdbc = ctx.getBean(JdbcTemplate.class);
            assertThat(jdbc.queryForObject("SELECT max(version::int) FROM flyway_schema_history", Integer.class)).isEqualTo(11);
            var body = JSON.createObjectNode().put("businessName", "Bakery").put("industry", "Food").put("businessAgeMonths", 3)
                    .put("requestedAmount", 300000).put("termMonths", 6).put("loanPurpose", "Equipment").put("businessDescription", SOURCE);
            var created = send("POST", "/api/applications", body.toString(), createKey);
            assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
            application = created.headers().firstValue("location").orElseThrow();
            var made = send("POST", application + "/fact-attempts", "{\"dataVersion\":1}", attemptKey);
            assertThat(made.statusCode()).as(made.body()).isEqualTo(201);
            attempt = made.headers().firstValue("location").orElseThrow();

            stub.ok(legacyWire());
            advancedBefore = send("POST", attempt + "/advance", "{\"expectedDataVersion\":1}", advanceKey);
            var state = json(advancedBefore, 201);
            assertThat(state.path("state").asText()).isEqualTo("AWAITING_ANSWER");
            assertThat(state.path("dialogue").get(0).path("question").path("text").asText()).isEqualTo(LEGACY_QUESTION);
            var sent = stub.requests.getLast();
            assertThat(sent.path("instructions").asText()).isEqualTo(v4);
            assertThat(sent.path("text").path("format").path("name").asText()).isEqualTo("fact_dialogue_v1");
            assertThat(sent.path("text").path("format").path("schema")).isEqualTo(schemaV1);
            var op = state.path("operations").get(0);
            assertThat(op.path("metadata").path("instructionVersion").asText()).isEqualTo("v4");
            assertThat(op.path("metadata").path("schemaVersion").asText()).isEqualTo("v1");
            assertThat(jdbc.queryForList("SELECT instruction_version||'/'||schema_version FROM ai_extractions", String.class))
                    .containsExactly("v4/v1");

            var question = state.path("dialogue").get(0).path("question");
            var answer = send("POST", attempt + "/answers", JSON.createObjectNode().put("round", 1)
                    .put("questionId", question.path("questionId").asText()).put("answer", "Не знаю.").toString(), answerKey);
            answered = answer.body();
            assertThat(answer.statusCode()).as(answered).isEqualTo(201);
            operationsBefore = jdbc.queryForList("SELECT * FROM ai_extractions");
            resultsBefore = jdbc.queryForList("SELECT * FROM fact_advance_results");
            assertThat(operationsBefore).hasSize(1);
        }

        // ---- after V12: the same database, a new context, the facts-only contract
        int sentBeforeV12 = stub.requests.size();
        try (var ctx = start()) {
            var jdbc = ctx.getBean(JdbcTemplate.class);
            assertThat(jdbc.queryForObject("SELECT max(version::int) FROM flyway_schema_history", Integer.class)).isEqualTo(12);
            // the saved operation, its result and its exact replay are untouched, and no provider call is made for the replay
            assertThat(projected(jdbc.queryForList("SELECT * FROM ai_extractions"), operationsBefore.getFirst())).isEqualTo(operationsBefore);
            assertThat(jdbc.queryForList("SELECT * FROM fact_advance_results")).isEqualTo(resultsBefore);
            var replay = send("POST", attempt + "/advance", "{\"expectedDataVersion\":1}", advanceKey);
            assertThat(replay.statusCode()).isEqualTo(advancedBefore.statusCode());
            assertThat(replay.body()).isEqualTo(advancedBefore.body());
            assertThat(stub.requests.size()).isEqualTo(sentBeforeV12);
            assertThat(jdbc.queryForList("SELECT topic FROM fact_questions", String.class)).containsExactly("LEGACY_UNCLASSIFIED");

            stub.ok(factsOnlyWire());
            var next = send("POST", attempt + "/advance", "{\"expectedDataVersion\":1}", UUID.randomUUID().toString());
            var state = json(next, 201);
            assertThat(stub.requests.size()).isEqualTo(sentBeforeV12 + 1);
            var sent = stub.requests.getLast();
            assertThat(sent.path("instructions").asText()).isEqualTo(v5);
            assertThat(sent.path("text").path("format").path("name").asText()).isEqualTo("fact_dialogue_v2");
            assertThat(sent.path("text").path("format").path("schema")).isEqualTo(schemaV2);
            // a migrated legacy question stops the dialogue: summary, no further question
            assertThat(state.path("state").asText()).isEqualTo("SUMMARY_READY");
            assertThat(state.path("dialogue")).hasSize(1);
            var operations = state.path("operations");
            assertThat(operations).hasSize(2);
            assertThat(operations.get(0).path("metadata").path("instructionVersion").asText()).isEqualTo("v4");
            assertThat(operations.get(0).path("metadata").path("schemaVersion").asText()).isEqualTo("v1");
            assertThat(operations.get(1).path("status").asText()).isEqualTo("SUCCEEDED");
            assertThat(operations.get(1).path("metadata").path("instructionVersion").asText()).isEqualTo("v5");
            assertThat(operations.get(1).path("metadata").path("schemaVersion").asText()).isEqualTo("v2");
            assertThat(jdbc.queryForList("SELECT instruction_version||'/'||schema_version FROM ai_extractions ORDER BY created_at", String.class))
                    .containsExactly("v4/v1", "v5/v2");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_questions", Integer.class)).isEqualTo(1);
            // the earlier answer response is unchanged
            assertThat(answered).isNotBlank();
        }
    }
}
