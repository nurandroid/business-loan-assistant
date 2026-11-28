package com.nurlan.loanassistant.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nurlan.loanassistant.facts.ClarificationPlanner.Topic;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import okhttp3.EventListener;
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
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * TASK-028: scripted offline regression for TASK-026-KNOWN1. The production REAL dialogue adapter talks to a
 * loopback stub that repeats the obligation-payment question after S12-A2. This is not a live model observation.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "loan.ai.mode=REAL")
@Testcontainers
@Import(S12OfflineDialogueRegressionTest.LocalAdapter.class)
class S12OfflineDialogueRegressionTest {
    @Container static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17.12");
    static final ObjectMapper JSON = new ObjectMapper();
    static final OpenAiBusinessFactsExtractorTest STUB = startStub();

    static OpenAiBusinessFactsExtractorTest startStub() {
        try {
            var stub = new OpenAiBusinessFactsExtractorTest();
            stub.start();
            return stub;
        } catch (Exception ex) { throw new ExceptionInInitializerError(ex); }
    }

    @TestConfiguration static class LocalAdapter {
        @Bean @Primary FactDialogueAdapter localDialogueAdapter() {
            return OpenAiFactDialogueAdapter.forLocalTests(STUB.url, Duration.ofSeconds(2), Duration.ofSeconds(5),
                    EventListener.NONE);
        }
    }

    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", DB::getJdbcUrl);
        p.add("spring.datasource.username", DB::getUsername);
        p.add("spring.datasource.password", DB::getPassword);
    }

    @AfterAll static void stop() { STUB.stop(); }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    final HttpClient http = HttpClient.newHttpClient();

    // Server diagnostic events of FactAdvanceService (TASK-032 fifth-round case).
    ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> events;
    ch.qos.logback.classic.Logger diagnostics;
    @BeforeEach void captureDiagnostics() {
        diagnostics = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(com.nurlan.loanassistant.facts.FactAdvanceService.class);
        events = new ch.qos.logback.core.read.ListAppender<>();
        events.start();
        diagnostics.addAppender(events);
    }
    @AfterEach void releaseDiagnostics() { diagnostics.detachAppender(events); events.stop(); }

    HttpResponse<String> send(String method, String path, String body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).timeout(Duration.ofSeconds(15));
        if (body != null) builder.header("Content-Type", "application/json");
        if (!"GET".equals(method)) builder.header("Idempotency-Key", UUID.randomUUID().toString());
        return http.send(builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    JsonNode created(HttpResponse<String> r) throws Exception {
        assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
        return JSON.readTree(r.body());
    }

    /**
     * Provider response of the V12 contract (TASK-036): facts only, no question and no readiness flag. Only operating
     * expenses are known (quoted from the source); everything else UNKNOWN.
     */
    static String wire(String source) {
        return wire(source, null);
    }

    /** As above, optionally with the repayment-source fact the provider proposes (default: UNKNOWN). */
    static String wire(String source, ObjectNode repaymentSource) {
        var facts = OpenAiBusinessFactsExtractorTest.empty();
        if (repaymentSource != null) facts.set("repaymentSource", repaymentSource);
        var expenses = OpenAiBusinessFactsExtractorTest.known(new BigDecimal("250000"), "MONTH",
                "Расходы 250000 рублей в месяц", true);
        ((ObjectNode) expenses.withArray("candidates").get(0)).put("origin", "SOURCE_TEXT").putNull("round");
        facts.set("operatingExpenses", expenses);
        assertThat(source).contains("Расходы 250000 рублей в месяц");
        var root = JSON.createObjectNode().put("capacityExceeded", false);
        var result = root.putObject("result");
        result.set("facts", facts);
        return root.toString();
    }

    String answerBody(JsonNode attempt, String text) {
        var dialogue = attempt.path("dialogue");
        var question = dialogue.get(dialogue.size() - 1).path("question");
        return JSON.createObjectNode().put("round", question.path("round").asInt())
                .put("questionId", question.path("questionId").asText()).put("answer", text).toString();
    }

    JsonNode advance(String attempt) throws Exception {
        return created(send("POST", attempt + "/advance", "{\"expectedDataVersion\":1}"));
    }

    JsonNode answer(String attempt, JsonNode current, String text) throws Exception {
        return created(send("POST", attempt + "/answers", answerBody(current, text)));
    }

    static final String PRIVATE = "PRIVATE-MARKER-9c1d";

    /** A valid V12-contract provider response with all four facts UNKNOWN. */
    static String emptyWire() {
        var root = JSON.createObjectNode().put("capacityExceeded", false);
        root.putObject("result").set("facts", OpenAiBusinessFactsExtractorTest.empty());
        return root.toString();
    }

    /** The same response with the pre-V12 {@code question} and {@code sufficient} fields, which the V12 contract rejects. */
    static String legacyShapedWire(String question) throws Exception {
        var root = (ObjectNode) JSON.readTree(emptyWire());
        var result = (ObjectNode) root.path("result");
        result.put("sufficient", false);
        result.putObject("question").put("text", question);
        return root.toString();
    }

    /**
     * Compatibility fixture: a fifth accepted round on top of four normal ones. A fresh V12 attempt never gets there (four canonical
     * topics), but a pre-V12 or migrated attempt can. The rows are added on one connection with triggers and foreign keys disabled
     * (test-only seam, as for operation expiry): operation five is a copy of operation four, its question and answer are legacy rows.
     */
    void addLegacyFifthRound(UUID application, UUID attempt) {
        UUID operation = UUID.randomUUID(), question = UUID.randomUUID();
        String key = "application_id='" + application + "' AND attempt_id='" + attempt + "'";
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) c -> {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try (var s = c.createStatement()) {
                s.execute("SET LOCAL session_replication_role=replica");
                s.execute("CREATE TEMP TABLE legacy_op ON COMMIT DROP AS SELECT * FROM ai_extractions WHERE " + key
                        + " AND expected_round=3 AND status='SUCCEEDED'");
                s.execute("UPDATE legacy_op SET operation_id='" + operation + "', idempotency_key='" + UUID.randomUUID()
                        + "', expected_round=4");
                s.execute("INSERT INTO ai_extractions SELECT * FROM legacy_op");
                s.execute("INSERT INTO fact_questions(application_id,attempt_id,round,question_id,question,operation_id,topic) VALUES ('"
                        + application + "','" + attempt + "',5,'" + question + "','Legacy question five?','" + operation + "','LEGACY_UNCLASSIFIED')");
                s.execute("INSERT INTO fact_answers(application_id,attempt_id,round,question_id,question,operation_id,original_answer,"
                        + "normalized_answer,idempotency_key,request_fingerprint) VALUES ('" + application + "','" + attempt + "',5,'"
                        + question + "','Legacy question five?','" + operation + "','Answer five.','Answer five.','" + UUID.randomUUID()
                        + "','legacy-fixture')");
                s.execute("UPDATE fact_attempts SET processed_rounds=4, completed_rounds=5 WHERE " + key);
                c.commit();
            } catch (java.sql.SQLException ex) { c.rollback(); throw ex; } finally { c.setAutoCommit(auto); }
            return null;
        });
    }

    /**
     * TASK-036: on a five-answer compatibility history the V12 contract rejects a legacy-shaped response (a question the model
     * must no longer propose) safely, and a facts-only response ends in the summary without a sixth question.
     */
    @Test void fiveAnswerCompatibilityHistoryUsesFactsOnlyContractAndEndsInSummary() throws Exception {
        jdbc.update("UPDATE ai_budget SET limit_usd = 50 WHERE id = 1");
        JsonNode s12 = JSON.readTree(Files.readString(Path.of("evaluation/corpus-v1/S12.json")));
        for (int i = 0; i < 4; i++) STUB.ok(emptyWire());
        var application = created(send("POST", "/api/applications", s12.path("application").toString()));
        UUID applicationId = UUID.fromString(application.path("id").asText());
        var location = send("POST", "/api/applications/" + applicationId + "/fact-attempts", "{\"dataVersion\":1}");
        assertThat(location.statusCode()).as(location.body()).isEqualTo(201);
        String attempt = location.headers().firstValue("location").orElseThrow();
        UUID attemptId = UUID.fromString(attempt.substring(attempt.lastIndexOf('/') + 1));
        var a = advance(attempt);
        for (int i = 1; i <= 4; i++) {
            a = answer(attempt, a, "Answer " + i + ".");
            if (i < 4) a = advance(attempt);
        }
        assertThat(a.path("completedRounds").asInt()).isEqualTo(4);
        addLegacyFifthRound(applicationId, attemptId);
        var state = JSON.readTree(send("GET", attempt, null).body());
        assertThat(state.path("state").asText()).isEqualTo("COLLECTING");
        assertThat(state.path("completedRounds").asInt()).isEqualTo(5);
        assertThat(state.path("processedRounds").asInt()).isEqualTo(4);
        assertThat(state.path("dialogue")).hasSize(5);

        // A legacy-shaped response (question and sufficient fields, text is a private marker) is an extra-field shape violation.
        events.list.clear();
        STUB.ok(legacyShapedWire(PRIVATE));
        int sentBefore = STUB.requests.size();
        var failed = send("POST", attempt + "/advance", "{\"expectedDataVersion\":1}");
        assertThat(failed.statusCode()).as(failed.body()).isEqualTo(201);
        assertThat(STUB.requests.size() - sentBefore).isEqualTo(1);
        var sent = JSON.readTree(STUB.requests.getLast().path("input").asText());
        assertThat(sent.path("history")).hasSize(5);
        assertThat(STUB.requests.getLast().path("text").path("format").path("name").asText()).isEqualTo("fact_dialogue_v2");

        var operations = JSON.readTree(failed.body()).path("operations");
        var operation = operations.get(operations.size() - 1);
        assertThat(operation.path("status").asText()).isEqualTo("FAILED");
        assertThat(operation.path("error").path("code").asText()).isEqualTo("INVALID_RESPONSE");
        assertThat(operation.path("metadata").path("instructionVersion").asText()).isEqualTo("v5");
        assertThat(operation.path("metadata").path("schemaVersion").asText()).isEqualTo("v2");
        assertThat(failed.body()).doesNotContain("SHAPE").doesNotContain("reason").doesNotContain(PRIVATE);
        UUID operationId = UUID.fromString(operation.path("operationId").asText());
        var lines = events.list.stream().map(e -> e.getFormattedMessage()).toList();
        assertThat(lines).containsExactly("fact_dialogue_invalid_response operation=" + operationId + " reason=SHAPE");
        assertThat(events.list.get(0).getArgumentArray()).hasSize(2);
        assertThat(events.list.get(0).getThrowableProxy()).isNull();
        // the rejected result is not published: no sixth question, the attempt stays collecting with saved progress
        assertThat(JSON.readTree(failed.body()).path("dialogue")).hasSize(5);
        assertThat(JSON.readTree(failed.body()).path("state").asText()).isEqualTo("COLLECTING");
        assertThat(JSON.readTree(failed.body()).path("processedRounds").asInt()).isEqualTo(4);

        // A facts-only response on the same history ends in the summary: never a sixth question.
        events.list.clear();
        STUB.ok(emptyWire());
        var summary = send("POST", attempt + "/advance", "{\"expectedDataVersion\":1}");
        assertThat(summary.statusCode()).as(summary.body()).isEqualTo(201);
        var done = JSON.readTree(summary.body());
        assertThat(done.path("state").asText()).isEqualTo("SUMMARY_READY");
        assertThat(done.path("dialogue")).hasSize(5);
        assertThat(done.path("processedRounds").asInt()).isEqualTo(5);
        var last = done.path("operations").get(done.path("operations").size() - 1);
        assertThat(last.path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(last.path("result").path("question").isNull()).isTrue();
        assertThat(events.list).isEmpty();
    }

    /** Scripted run to the summary; only the last response (after the third answer) carries {@code finalRepayment}. */
    JsonNode runToSummary(JsonNode s12, String thirdAnswer, ObjectNode finalRepayment) throws Exception {
        String source = s12.path("application").path("businessDescription").asText();
        STUB.ok(wire(source));
        STUB.ok(wire(source));
        STUB.ok(wire(source));
        STUB.ok(wire(source, finalRepayment));
        var application = created(send("POST", "/api/applications", s12.path("application").toString()));
        var location = send("POST", "/api/applications/" + application.path("id").asText() + "/fact-attempts", "{\"dataVersion\":1}");
        assertThat(location.statusCode()).as(location.body()).isEqualTo(201);
        String attempt = location.headers().firstValue("location").orElseThrow();
        var a = advance(attempt);
        a = answer(attempt, a, s12.path("factBank").get(0).path("answer").asText());
        a = advance(attempt);
        a = answer(attempt, a, s12.path("factBank").get(1).path("answer").asText());
        a = advance(attempt);
        a = answer(attempt, a, thirdAnswer);
        return advance(attempt);
    }

    /** TASK-031/036: instruction v5 and schema v2 are what the production adapter sends and records on V12; UNKNOWN and NONE stay distinct. */
    @Test void undeterminedRepaymentSourceStaysUnknownAndExplicitAbsenceStaysNone() throws Exception {
        JsonNode s12 = JSON.readTree(Files.readString(Path.of("evaluation/corpus-v1/S12.json")));
        String v5 = new String(OpenAiFactDialogueAdapterTest.class.getResourceAsStream("/ai/fact-dialogue-instruction-v5.txt")
                .readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        // The stub reports no usage, so each send keeps its UNKNOWN reservation; the isolated test database gets room for eight.
        jdbc.update("UPDATE ai_budget SET limit_usd = 50 WHERE id = 1");
        String canonicalThird = s12.path("factBank").get(2).path("answer").asText();
        var none = OpenAiBusinessFactsExtractorTest.unknown(false).put("state", "NONE");
        none.withArray("candidates").add(OpenAiBusinessFactsExtractorTest.candidate(null, null, "Источника погашения нет")
                .put("origin", "USER_ANSWER").put("round", 3));
        var cases = List.of(
                new Object[] {"UNKNOWN", canonicalThird, OpenAiBusinessFactsExtractorTest.unknown(false)},
                new Object[] {"NONE", "Источника погашения нет.", none});
        for (Object[] c : cases) {
            String expected = (String) c[0];
            int sentBefore = STUB.requests.size();
            var a = runToSummary(s12, (String) c[1], (ObjectNode) c[2]);
            assertThat(STUB.requests.size() - sentBefore).as(expected).isEqualTo(4);
            for (var request : STUB.requests.subList(sentBefore, STUB.requests.size())) {
                assertThat(request.path("instructions").asText()).isEqualTo(v5);
                assertThat(request.path("text").path("format").path("name").asText()).isEqualTo("fact_dialogue_v2");
            }

            assertThat(a.path("state").asText()).isEqualTo("SUMMARY_READY");
            var repayment = a.path("facts").path("repaymentSource");
            assertThat(repayment.path("state").asText()).as(expected).isEqualTo(expected);
            assertThat(repayment.path("value").isNull()).isTrue();
            var operations = a.path("operations");
            assertThat(operations).hasSize(4);
            for (var operation : operations) {
                assertThat(operation.path("metadata").path("instructionVersion").asText()).isEqualTo("v5");
                assertThat(operation.path("metadata").path("schemaVersion").asText()).isEqualTo("v2");
            }
            assertThat(operations.get(3).path("result").path("facts")).isEqualTo(a.path("facts"));
            UUID attemptId = UUID.fromString(a.path("attemptId").asText());
            assertThat(jdbc.queryForList("SELECT DISTINCT instruction_version FROM ai_extractions WHERE attempt_id = ?",
                    String.class, attemptId)).containsExactly("v5");
            assertThat(jdbc.queryForList("SELECT DISTINCT schema_version FROM ai_extractions WHERE attempt_id = ?",
                    String.class, attemptId)).containsExactly("v2");
            assertThat(jdbc.queryForObject("""
                    SELECT fact_result->'facts'->'repaymentSource'->>'state' FROM ai_extractions
                    WHERE attempt_id = ? ORDER BY created_at DESC LIMIT 1
                    """, String.class, attemptId)).isEqualTo(expected);
        }
    }

    @Test void plannerAsksEachTopicOnceInOrderAndEndsInSummaryOnFactsOnlyResponses() throws Exception {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE version = '12' AND success",
                Integer.class)).isEqualTo(1);
        JsonNode s12 = JSON.readTree(Files.readString(Path.of("evaluation/corpus-v1/S12.json")));
        assertThat(s12.path("scenarioId").asText()).isEqualTo("S12");
        String source = s12.path("application").path("businessDescription").asText();
        var bank = s12.path("factBank");
        assertThat(bank.get(0).path("id").asText()).isEqualTo("S12-A1");
        assertThat(bank.get(1).path("id").asText()).isEqualTo("S12-A2");
        assertThat(bank.get(2).path("id").asText()).isEqualTo("S12-A3");

        // The provider script is facts only (V12 contract): it can neither repeat a question nor end the dialogue.
        STUB.ok(wire(source));
        STUB.ok(wire(source));
        STUB.ok(wire(source));
        STUB.ok(wire(source));
        int sentBefore = STUB.requests.size();

        var application = created(send("POST", "/api/applications", s12.path("application").toString()));
        String attempt = "/api/applications/" + application.path("id").asText() + "/fact-attempts";
        var location = send("POST", attempt, "{\"dataVersion\":1}");
        attempt = location.headers().firstValue("location").orElseThrow();
        assertThat(location.statusCode()).as(location.body()).isEqualTo(201);

        var a = advance(attempt);
        assertThat(a.path("state").asText()).isEqualTo("AWAITING_ANSWER");
        a = answer(attempt, a, bank.get(0).path("answer").asText());
        a = advance(attempt);
        assertThat(a.path("state").asText()).isEqualTo("AWAITING_ANSWER");
        a = answer(attempt, a, bank.get(1).path("answer").asText());
        var next = send("POST", attempt + "/advance", "{\"expectedDataVersion\":1}");
        assertThat(next.statusCode()).as(next.body()).isEqualTo(201);
        a = JSON.readTree(next.body());
        assertThat(a.path("state").asText()).isEqualTo("AWAITING_ANSWER");
        a = answer(attempt, a, bank.get(2).path("answer").asText());
        a = advance(attempt);

        // Four sends: three produced the next planned question; the fourth finds every eligible topic asked and ends in the summary.
        assertThat(STUB.requests.size() - sentBefore).isEqualTo(4);
        for (var request : STUB.requests.subList(sentBefore, STUB.requests.size())) {
            assertThat(request.path("text").path("format").path("name").asText()).isEqualTo("fact_dialogue_v2");
            assertThat(request.path("text").path("format").path("schema").path("properties").path("result").toString())
                    .doesNotContain("\"question\"").doesNotContain("\"sufficient\"");
        }

        // Public history: each topic once, in order, with the planner's own wording.
        var dialogue = a.path("dialogue");
        assertThat(dialogue).hasSize(3);
        assertThat(List.of(dialogue.get(0).path("question").path("text").asText(),
                dialogue.get(1).path("question").path("text").asText(),
                dialogue.get(2).path("question").path("text").asText()))
                .containsExactly(Topic.MONTHLY_REVENUE.text(), Topic.EXISTING_OBLIGATION_PAYMENTS.text(),
                        Topic.REPAYMENT_SOURCE.text());
        for (int i = 0; i < 3; i++)
            assertThat(dialogue.get(i).path("answer").path("text").asText()).isEqualTo(bank.get(i).path("answer").asText());
        UUID attemptId = UUID.fromString(attempt.substring(attempt.lastIndexOf('/') + 1));
        assertThat(jdbc.queryForList("SELECT topic FROM fact_questions WHERE attempt_id = ? ORDER BY round", String.class, attemptId))
                .containsExactly("MONTHLY_REVENUE", "EXISTING_OBLIGATION_PAYMENTS", "REPAYMENT_SOURCE");

        // Terminal summary: no further question, UNKNOWN facts retained, expenses exact.
        assertThat(a.path("state").asText()).isEqualTo("SUMMARY_READY");
        assertThat(a.path("completedRounds").asInt()).isEqualTo(3);
        assertThat(a.path("processedRounds").asInt()).isEqualTo(3);
        var facts = a.path("facts");
        assertThat(facts.path("monthlyRevenue").path("state").asText()).isEqualTo("UNKNOWN");
        var obligations = facts.path("existingObligationPayments");
        assertThat(obligations.path("state").asText()).isEqualTo("UNKNOWN");
        assertThat(obligations.path("value").isNull()).isTrue();
        assertThat(obligations.path("period").isNull()).isTrue();
        assertThat(facts.path("repaymentSource").path("state").asText()).isEqualTo("UNKNOWN");
        var expenses = facts.path("operatingExpenses");
        assertThat(expenses.path("state").asText()).isEqualTo("KNOWN");
        assertThat(expenses.path("value").decimalValue()).isEqualByComparingTo("250000");
        assertThat(expenses.path("period").asText()).isEqualTo("MONTH");

        // Saved operation results agree with the public history and the terminal summary.
        var operations = a.path("operations");
        assertThat(operations).hasSize(4);
        for (int i = 0; i < 4; i++) assertThat(operations.get(i).path("status").asText()).isEqualTo("SUCCEEDED");
        for (int i = 0; i < 3; i++)
            assertThat(operations.get(i).path("result").path("question").path("text").asText())
                    .isEqualTo(dialogue.get(i).path("question").path("text").asText());
        var last = operations.get(3).path("result");
        assertThat(last.path("question").isNull()).isTrue();
        assertThat(last.path("sufficient").asBoolean()).isTrue();
        assertThat(last.path("facts").isObject()).isTrue();
        assertThat(last.path("facts")).isEqualTo(facts);
        assertThat(jdbc.queryForList("""
                SELECT fact_result->'question'->>'text' FROM ai_extractions WHERE attempt_id = ? ORDER BY created_at
                """, String.class, attemptId))
                .containsExactly(Topic.MONTHLY_REVENUE.text(), Topic.EXISTING_OBLIGATION_PAYMENTS.text(),
                        Topic.REPAYMENT_SOURCE.text(), null);
        assertThat(JSON.readTree(send("GET", attempt, null).body())).isEqualTo(a);
    }
}
