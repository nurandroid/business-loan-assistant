package com.nurlan.loanassistant.ai;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import okhttp3.EventListener;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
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
 * TASK-038. The frozen S03 and S07V12 inputs and answers (copied unchanged into test resources, so CI needs no external
 * folder) are served through the real HTTP service and the production REAL adapter; every provider response is a
 * HAND-WRITTEN loopback stub response. These tests verify application behaviour with supplied responses, not model behaviour.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "loan.ai.mode=REAL")
@Testcontainers
@Import(FrozenScenarioDialogueIntegrationTest.LocalAdapter.class)
class FrozenScenarioDialogueIntegrationTest {
    @Container static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17.12");
    static final ObjectMapper JSON = new ObjectMapper();
    static final OpenAiBusinessFactsExtractorTest STUB = startStub();
    /** Isolated evaluation-output directory outside Git: the system temporary directory. */
    static final Path CAPTURE_DIR = createCaptureDir();
    static final String PAYLOAD = "FICTIONAL-INTEGRATION-PAYLOAD-77b2";

    static OpenAiBusinessFactsExtractorTest startStub() {
        try { var stub = new OpenAiBusinessFactsExtractorTest(); stub.start(); return stub; }
        catch (Exception ex) { throw new ExceptionInInitializerError(ex); }
    }
    static Path createCaptureDir() {
        try { return Files.createTempDirectory("task038-capture"); } catch (IOException ex) { throw new ExceptionInInitializerError(ex); }
    }

    @TestConfiguration static class LocalAdapter {
        @Bean @Primary FactDialogueAdapter localDialogueAdapter() {
            return OpenAiFactDialogueAdapter.forLocalTests(STUB.url, Duration.ofSeconds(2), Duration.ofSeconds(5),
                    EventListener.NONE, DialogueOutputCapture.enabled(CAPTURE_DIR));
        }
    }

    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", DB::getJdbcUrl);
        p.add("spring.datasource.username", DB::getUsername);
        p.add("spring.datasource.password", DB::getPassword);
    }

    @AfterAll static void stop() throws IOException {
        STUB.stop();
        try (var files = Files.walk(CAPTURE_DIR)) { files.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete()); }
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach void clean() throws IOException {
        jdbc.update("UPDATE ai_budget SET limit_usd = 500 WHERE id = 1");
        Files.createDirectories(CAPTURE_DIR);
        try (var files = Files.list(CAPTURE_DIR)) { files.forEach(p -> p.toFile().delete()); }
    }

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
    JsonNode advance(String attempt) throws Exception { return created(send("POST", attempt + "/advance", "{\"expectedDataVersion\":1}")); }
    JsonNode answer(String attempt, JsonNode current, String text) throws Exception {
        var dialogue = current.path("dialogue");
        var question = dialogue.get(dialogue.size() - 1).path("question");
        return created(send("POST", attempt + "/answers", JSON.createObjectNode().put("round", question.path("round").asInt())
                .put("questionId", question.path("questionId").asText()).put("answer", text).toString()));
    }

    static JsonNode scenario(String id) throws Exception {
        var all = JSON.readTree(FrozenScenarioDialogueIntegrationTest.class.getResourceAsStream("/task038/frozen-scenarios.json"));
        for (var s : all.path("scenarios")) if (id.equals(s.path("id").asText())) return s;
        throw new IllegalArgumentException(id);
    }
    String start(JsonNode scenario) throws Exception {
        var application = created(send("POST", "/api/applications", scenario.path("application").toString()));
        var location = send("POST", "/api/applications/" + application.path("id").asText() + "/fact-attempts", "{\"dataVersion\":1}");
        assertThat(location.statusCode()).as(location.body()).isEqualTo(201);
        return location.headers().firstValue("location").orElseThrow();
    }

    // ---- hand-written provider responses (V12 facts-only contract)
    static ObjectNode cand(String origin, Integer round, Object value, String period, String quote) {
        var c = OpenAiBusinessFactsExtractorTest.candidate(value, period, quote).put("origin", origin);
        if (round == null) c.putNull("round"); else c.put("round", round);
        return c;
    }
    static ObjectNode conflict(boolean monetary, ObjectNode first, ObjectNode second, String description) {
        var f = OpenAiBusinessFactsExtractorTest.unknown(monetary).put("state", "CONFLICT").put("conflictDescription", description);
        f.withArray("candidates").add(first).add(second);
        return f;
    }
    static ObjectNode known(BigDecimal value, String quoteOrigin, Integer round, String quote) {
        var f = OpenAiBusinessFactsExtractorTest.unknown(true).put("state", "KNOWN").put("value", value).put("period", "MONTH");
        f.withArray("candidates").add(cand(quoteOrigin, round, value, "MONTH", quote));
        return f;
    }
    static String wire(Map<String, ObjectNode> facts) {
        var all = OpenAiBusinessFactsExtractorTest.empty();
        facts.forEach(all::set);
        var root = JSON.createObjectNode().put("capacityExceeded", false);
        root.putObject("result").set("facts", all);
        return root.toString();
    }

    static final String S03_ANSWER_QUOTE = "Верная цифра — 650000 рублей в месяц за июнь";

    Map<String, ObjectNode> s03Facts(ObjectNode revenue) {
        var none = OpenAiBusinessFactsExtractorTest.unknown(true).put("state", "NONE");
        none.withArray("candidates").add(cand("SOURCE_TEXT", null, null, null, "никаких обязательств нет"));
        var source = OpenAiBusinessFactsExtractorTest.unknown(false).put("state", "KNOWN").put("value", "из выручки кофейни");
        source.withArray("candidates").add(cand("SOURCE_TEXT", null, "из выручки кофейни", null, "из выручки кофейни"));
        return Map.of("monthlyRevenue", revenue,
                "operatingExpenses", known(new BigDecimal("420000"), "SOURCE_TEXT", null, "Расходы 420000 рублей в месяц"),
                "existingObligationPayments", none, "repaymentSource", source);
    }
    ObjectNode s03Conflict() {
        return conflict(true, cand("SOURCE_TEXT", null, new BigDecimal("800000"), "MONTH", "выручка за июнь 2026 года 800000 рублей в месяц"),
                cand("SOURCE_TEXT", null, new BigDecimal("650000"), "MONTH", "выручка за июнь 2026 года составляет 650000 рублей в месяц"),
                "Для июня 2026 года названы 800000 и 650000 рублей в месяц");
    }

    @Test void s03ExplicitCorrectionResolvesTheConflictAndKeepsTheEarlierOperation() throws Exception {
        var s03 = scenario("S03");
        String description = s03.path("application").path("businessDescription").asText();
        String answerText = s03.path("answers").path("MONTHLY_REVENUE").asText();
        assertThat(answerText).startsWith(S03_ANSWER_QUOTE);
        STUB.ok(wire(s03Facts(s03Conflict())));
        STUB.ok(wire(s03Facts(known(new BigDecimal("650000"), "USER_ANSWER", 1, S03_ANSWER_QUOTE))));
        int sentBefore = STUB.requests.size();
        String attempt = start(s03);

        var first = advance(attempt);
        assertThat(first.path("state").asText()).isEqualTo("AWAITING_ANSWER");
        assertThat(first.path("facts").path("monthlyRevenue").path("state").asText()).isEqualTo("CONFLICT");
        assertThat(first.path("facts").path("monthlyRevenue").path("candidates")).hasSize(2);
        assertThat(first.path("dialogue").get(0).path("question").path("text").asText())
                .isEqualTo(com.nurlan.loanassistant.facts.ClarificationPlanner.Topic.MONTHLY_REVENUE.text());
        var firstOperation = first.path("operations").get(0);

        var answered = answer(attempt, first, answerText);
        var done = advance(attempt);
        assertThat(done.path("state").asText()).isEqualTo("SUMMARY_READY");
        var revenue = done.path("facts").path("monthlyRevenue");
        assertThat(revenue.path("state").asText()).isEqualTo("KNOWN");
        assertThat(revenue.path("value").decimalValue()).isEqualByComparingTo("650000");
        assertThat(revenue.path("period").asText()).isEqualTo("MONTH");
        assertThat(revenue.path("candidates")).hasSize(1);
        assertThat(revenue.path("candidates").get(0).path("origin").asText()).isEqualTo("USER_ANSWER");
        assertThat(revenue.path("candidates").get(0).path("round").asInt()).isEqualTo(1);
        assertThat(answerText).contains(revenue.path("candidates").get(0).path("quote").asText());
        assertThat(done.path("facts").path("operatingExpenses").path("value").decimalValue()).isEqualByComparingTo("420000");
        assertThat(answered.path("dialogue").get(0).path("answer").path("text").asText()).isEqualTo(answerText);

        // earlier operation history is unchanged: the first operation still holds the CONFLICT with both original citations
        var operations = done.path("operations");
        assertThat(operations).hasSize(2);
        assertThat(operations.get(0)).isEqualTo(firstOperation);
        var oldRevenue = operations.get(0).path("result").path("facts").path("monthlyRevenue");
        assertThat(oldRevenue.path("state").asText()).isEqualTo("CONFLICT");
        for (var c : oldRevenue.path("candidates")) {
            assertThat(c.path("origin").asText()).isEqualTo("SOURCE_TEXT");
            assertThat(description).contains(c.path("quote").asText());
        }
        assertThat(operations.get(1).path("result").path("facts")).isEqualTo(done.path("facts"));
        for (var op : operations) {
            assertThat(op.path("metadata").path("instructionVersion").asText()).isEqualTo("v7");
            assertThat(op.path("metadata").path("schemaVersion").asText()).isEqualTo("v2");
        }
        // v7/v2 wire request with the frozen description and the saved answer
        assertThat(STUB.requests.size() - sentBefore).isEqualTo(2);
        var second = STUB.requests.getLast();
        assertThat(second.path("instructions").asText()).isEqualTo(OpenAiFactDialogueAdapterTest.res("fact-dialogue-instruction-v7.txt"));
        assertThat(second.path("text").path("format").path("name").asText()).isEqualTo("fact_dialogue_v2");
        var input = JSON.readTree(second.path("input").asText());
        assertThat(input.path("businessDescription").asText()).isEqualTo(description);
        assertThat(input.path("history").get(0).path("answer").asText()).isEqualTo(answerText);
        assertThat(Files.list(CAPTURE_DIR).count()).isZero();
    }

    @Test void s07v12UnresolvedExpenseConflictStaysConflictThroughFourTopicsAndFiveOperations() throws Exception {
        var s07 = scenario("S07V12");
        String description = s07.path("application").path("businessDescription").asText();
        var answers = s07.path("answers");
        var expenses = conflict(true, cand("SOURCE_TEXT", null, new BigDecimal("200000"), "MONTH", "расходы за месяц указаны 200000 рублей в месяц"),
                cand("SOURCE_TEXT", null, new BigDecimal("260000"), "MONTH", "расходы составляют 260000 рублей в месяц"),
                "Для одного месяца названы расходы 200000 и 260000 рублей в месяц");
        for (int i = 0; i < 5; i++) STUB.ok(wire(Map.of("operatingExpenses", expenses)));
        String attempt = start(s07);

        var topics = List.of("MONTHLY_REVENUE", "OPERATING_EXPENSES", "EXISTING_OBLIGATION_PAYMENTS", "REPAYMENT_SOURCE");
        var a = advance(attempt);
        for (int i = 0; i < 4; i++) {
            assertThat(a.path("state").asText()).isEqualTo("AWAITING_ANSWER");
            a = answer(attempt, a, answers.path(topics.get(i)).asText());
            a = advance(attempt);
        }
        assertThat(a.path("state").asText()).isEqualTo("SUMMARY_READY");
        assertThat(a.path("dialogue")).hasSize(4);
        var facts = a.path("facts");
        assertThat(facts.path("monthlyRevenue").path("state").asText()).isEqualTo("UNKNOWN");
        assertThat(facts.path("existingObligationPayments").path("state").asText()).isEqualTo("UNKNOWN");
        assertThat(facts.path("repaymentSource").path("state").asText()).isEqualTo("UNKNOWN");
        var expense = facts.path("operatingExpenses");
        assertThat(expense.path("state").asText()).isEqualTo("CONFLICT");
        assertThat(expense.path("value").isNull()).isTrue();
        assertThat(expense.path("candidates")).hasSize(2);
        for (var c : expense.path("candidates")) {
            assertThat(c.path("origin").asText()).isEqualTo("SOURCE_TEXT");
            assertThat(description).contains(c.path("quote").asText());
        }
        // the inability answer adds no candidate and no number; four topics were asked once, in order
        assertThat(expense.toString()).doesNotContain("USER_ANSWER");
        assertThat(a.path("operations")).hasSize(5);
        for (int i = 0; i < 5; i++) {
            var op = a.path("operations").get(i);
            assertThat(op.path("status").asText()).isEqualTo("SUCCEEDED");
            assertThat(op.path("metadata").path("instructionVersion").asText()).isEqualTo("v7");
            assertThat(op.path("result").path("facts").path("operatingExpenses").path("state").asText()).isEqualTo("CONFLICT");
        }
        UUID attemptId = UUID.fromString(attempt.substring(attempt.lastIndexOf('/') + 1));
        assertThat(jdbc.queryForList("SELECT topic FROM fact_questions WHERE attempt_id = ? ORDER BY round", String.class, attemptId))
                .containsExactlyElementsOf(topics);
    }

    // ---- capture write failure keeps the public failure and the durable accounting
    /** Status of the first operation, what the API shows and what is durable, with ids and times left out. */
    record Outcome(String publicStatus, String code, String instruction, String schema, String sendsAndAccounting, String ledger,
                   String state) {}

    Outcome outcome(JsonNode attemptJson) {
        var op = attemptJson.path("operations").get(0);
        UUID operationId = UUID.fromString(op.path("operationId").asText());
        String row = jdbc.queryForObject("SELECT status || '|' || coalesce(error_code,'') || '|' || coalesce(sends::text,'') || '|' || accounting_status"
                + " || '|' || coalesce(reserved_usd::text,'') || '|' || coalesce(estimated_usd::text,'')"
                + " FROM ai_extractions WHERE operation_id = ?", String.class, operationId);
        String ledger = String.join(";", jdbc.queryForList("SELECT send_no || ':' || outcome || ':' || coalesce(input_tokens::text,'') || ':'"
                + " || coalesce(output_tokens::text,'') FROM ai_provider_sends WHERE operation_id = ? ORDER BY send_no", String.class, operationId));
        return new Outcome(op.path("status").asText(), op.path("error").path("code").asText(),
                op.path("metadata").path("instructionVersion").asText(), op.path("metadata").path("schemaVersion").asText(),
                row, ledger, attemptJson.path("state").asText());
    }

    String badWire() {
        // an exact-looking citation that is not in the description: rejected as CITATION_MEMBERSHIP
        return wire(s03Facts(known(new BigDecimal("650000"), "SOURCE_TEXT", null, "not in the description " + PAYLOAD)));
    }

    @Test void captureWriteFailureLeavesThePublicFailureAndDurableAccountingUnchanged() throws Exception {
        var s03 = scenario("S03");
        var logger = (Logger) LoggerFactory.getLogger(DialogueOutputCapture.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            // run 1: the capture destination exists, so the rejected output is saved
            STUB.ok(badWire());
            var withCapture = advanceRaw(start(s03));
            Outcome saved = outcome(JSON.readTree(withCapture.body()));
            assertThat(saved.publicStatus()).isEqualTo("FAILED");
            assertThat(saved.code()).isEqualTo("INVALID_RESPONSE");
            assertThat(withCapture.body()).doesNotContain(PAYLOAD);
            try (var files = Files.list(CAPTURE_DIR)) {
                var list = files.toList();
                assertThat(list).singleElement().satisfies(f -> {
                    assertThat(f.getFileName().toString()).contains("-round0-CITATION_MEMBERSHIP-");
                    assertThat(Files.readString(f, StandardCharsets.UTF_8)).isEqualTo(badWire());
                });
            }
            // run 2: the destination is gone, so the write fails; nothing else changes
            Files.delete(Files.list(CAPTURE_DIR).findFirst().orElseThrow());
            Files.delete(CAPTURE_DIR);
            appender.list.clear();
            try {
                STUB.ok(badWire());
                var failedWrite = advanceRaw(start(s03));
                assertThat(failedWrite.statusCode()).isEqualTo(withCapture.statusCode());
                Outcome unsaved = outcome(JSON.readTree(failedWrite.body()));
                assertThat(unsaved).isEqualTo(saved);
                assertThat(failedWrite.body()).doesNotContain(PAYLOAD);
                assertThat(appender.list).isNotEmpty();
                for (var event : appender.list)
                    assertThat(event.getFormattedMessage() + event.getThrowableProxy()).doesNotContain(PAYLOAD).doesNotContain(CAPTURE_DIR.toString());
            } finally { Files.createDirectories(CAPTURE_DIR); }
        } finally { logger.detachAppender(appender); }
    }

    /**
     * Synthetic provider body whose output text ends in an unpaired UTF-16 code unit (U+D800, sent as a JSON escape). It cannot be
     * saved as UTF-8 without substitution, so it is saved as raw UTF-16LE code units in a separately named artifact.
     */
    @Test void unpairedSurrogateOutputIsCapturedLosslesslyAndKeepsFailureAndAccounting() throws Exception {
        var s03 = scenario("S03");
        String expectedText = "{\"x\":" + '\ud800';
        String body = "{\"id\":\"resp_test\",\"object\":\"response\",\"created_at\":1,\"model\":\"" + OpenAiFactDialogueAdapter.MODEL
                + "\",\"status\":\"completed\",\"output\":[{\"id\":\"msg_test\",\"type\":\"message\",\"role\":\"assistant\","
                + "\"status\":\"completed\",\"content\":[{\"type\":\"output_text\",\"annotations\":[],"
                + "\"text\":\"{\\\"x\\\":\\ud800\"}]}]}";
        // baseline: an ordinary rejection of the same attempt shape, for the accounting comparison
        STUB.ok(badWire());
        Outcome baseline = outcome(JSON.readTree(advanceRaw(start(s03)).body()));
        try (var files = Files.list(CAPTURE_DIR)) { files.forEach(p -> p.toFile().delete()); }

        STUB.plans.add(new OpenAiBusinessFactsExtractorTest.Plan(200, body, false));
        int before = STUB.requests.size();
        var response = advanceRaw(start(s03));
        assertThat(STUB.requests.size() - before).isEqualTo(1);
        Outcome outcome = outcome(JSON.readTree(response.body()));
        assertThat(outcome.publicStatus()).isEqualTo("FAILED");
        assertThat(outcome.code()).isEqualTo("INVALID_RESPONSE");
        assertThat(outcome.sendsAndAccounting()).isEqualTo(baseline.sendsAndAccounting());
        assertThat(outcome.ledger()).isEqualTo(baseline.ledger());
        try (var files = Files.list(CAPTURE_DIR)) {
            var list = files.toList();
            assertThat(list).singleElement().satisfies(f -> {
                String name = f.getFileName().toString();
                assertThat(name).contains("-round0-JSON_SYNTAX-").endsWith(".utf16le.bin");
                byte[] bytes = Files.readAllBytes(f);
                assertThat(bytes).hasSize(expectedText.length() * 2);
                var recovered = new StringBuilder();
                for (int i = 0; i < bytes.length; i += 2) recovered.append((char) ((bytes[i] & 0xff) | ((bytes[i + 1] & 0xff) << 8)));
                assertThat(recovered.toString()).isEqualTo(expectedText);
                assertThat(recovered.charAt(recovered.length() - 1)).isEqualTo('\ud800');
            });
        }
    }

    @Test void wellFormedTextStaysPlainUtf8() {
        assertThat(DialogueOutputCapture.hasUnpairedSurrogate("Выручка 😀 650000")).isFalse();
        assertThat(DialogueOutputCapture.hasUnpairedSurrogate("a\uD83Db")).isTrue();
        assertThat(DialogueOutputCapture.hasUnpairedSurrogate("\uDE00")).isTrue();
        assertThat(DialogueOutputCapture.hasUnpairedSurrogate("end\uD800")).isTrue();
    }

    HttpResponse<String> advanceRaw(String attempt) throws Exception {
        return send("POST", attempt + "/advance", "{\"expectedDataVersion\":1}");
    }
}
