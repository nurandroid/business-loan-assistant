package com.nurlan.loanassistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nurlan.loanassistant.ai.BusinessFactsExtractor;
import com.nurlan.loanassistant.ai.MonthlyRevenueExtractor;
import com.nurlan.loanassistant.application.ApplicationRepository;
import com.nurlan.loanassistant.facts.FactAttemptRepository;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"loan.ai.mode=REAL", "loan.ai.api-key=fictional-task012-key"})
@Testcontainers
class FactAttemptHttpIntegrationTest {
    @Container static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17.12");
    static final ObjectMapper JSON = new ObjectMapper();
    static final List<ObjectNode> SAMPLES = new CopyOnWriteArrayList<>();
    final HttpClient client = HttpClient.newHttpClient();
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired ApplicationContext context;
    @MockitoSpyBean ApplicationRepository applications;
    @MockitoSpyBean FactAttemptRepository attempts;
    @MockitoBean MonthlyRevenueExtractor extractor;

    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", DB::getJdbcUrl);
        p.add("spring.datasource.username", DB::getUsername);
        p.add("spring.datasource.password", DB::getPassword);
    }
    @AfterAll static void captures() throws Exception {
        JSON.writerWithDefaultPrettyPrinter().writeValue(Path.of("target/http-fact-attempt-samples.json").toFile(), SAMPLES);
    }
    @AfterEach void noProvider() {
        verifyNoInteractions(extractor);
        assertThat(context.getBeansOfType(BusinessFactsExtractor.class)).isEmpty();
        reset(applications, attempts);
    }
    static ObjectNode draft() {
        return JSON.createObjectNode().put("businessName", "Bakery").put("industry", "Food")
                .put("businessAgeMonths", 3).put("requestedAmount", 300000).put("termMonths", 6)
                .put("loanPurpose", "Equipment").put("businessDescription", "Выручка пока не указана.");
    }
    static String key() { return UUID.randomUUID().toString(); }
    HttpResponse<String> send(String method, String path, String raw, String type, String... keys) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).timeout(Duration.ofSeconds(20));
        if (type != null) b.header("Content-Type", type);
        for (String k : keys) b.header("Idempotency-Key", k);
        var r = client.send(b.method(method, raw == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(raw)).build(), HttpResponse.BodyHandlers.ofString());
        capture(SAMPLES, method, path, r);
        return r;
    }
    static void capture(List<ObjectNode> samples, String method, String path, HttpResponse<String> r) {
        samples.add(JSON.createObjectNode().put("method", method.toLowerCase()).put("path", path)
                .put("status", r.statusCode()).put("body", r.body())
                .put("contentType", r.headers().firstValue("content-type").orElse(""))
                .put("location", r.headers().firstValue("location").orElse("")));
    }
    JsonNode body(HttpResponse<String> r) throws Exception { return JSON.readTree(r.body()); }
    String location(HttpResponse<String> r) { return r.headers().firstValue("location").orElseThrow(); }
    HttpResponse<String> get(String path) throws Exception { return send("GET", path, null, null); }
    String application(String k) throws Exception {
        var r = send("POST", "/api/applications", draft().toString(), "application/json", k);
        assertThat(r.statusCode()).isEqualTo(201);
        return location(r);
    }
    HttpResponse<String> create(String path, int version, String k) throws Exception {
        return send("POST", path + "/fact-attempts", "{\"dataVersion\":" + version + "}", "application/json", k);
    }
    HttpResponse<String> put(String path, int version, String industry, String k) throws Exception {
        return send("PUT", path, draft().put("expectedDataVersion", version).put("industry", industry).toString(),
                "application/json", k);
    }
    void error(HttpResponse<String> r, int status, String code) throws Exception {
        assertThat(r.statusCode()).as(r.body()).isEqualTo(status);
        assertThat(body(r).path("code").asText()).isEqualTo(code);
        assertThat(body(r).path("fieldErrors").isArray()).isTrue();
        if (!code.equals("VALIDATION_FAILED")) assertThat(body(r).path("fieldErrors")).isEmpty();
        assertThat(r.body()).doesNotContain("SQLException", "stackTrace", "fictional-task012-key", "INSERT INTO");
    }
    UUID id(String path) { return UUID.fromString(path.substring(path.lastIndexOf('/') + 1)); }
    int count(String table, String path) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE application_id=?", Integer.class, id(path));
    }
    void replay(HttpResponse<String> saved, HttpResponse<String> replay) {
        assertThat(replay.statusCode()).isEqualTo(201);
        assertThat(replay.body()).isEqualTo(saved.body());
        assertThat(replay.headers().firstValue("location")).isEqualTo(saved.headers().firstValue("location"));
    }

    @Test void createReadListReplayScopesAndSupersession() throws Exception {
        String k = key(), path = application(k), other = application(key());
        var current = get(path);
        var budget = jdbc.queryForList("SELECT * FROM ai_budget");
        assertThat(body(get(path + "/fact-attempts"))).isEmpty();
        var first = create(path, 1, k);
        assertThat(first.statusCode()).isEqualTo(201);
        var f = body(first);
        assertThat(f.size()).isEqualTo(10);
        assertThat(f.path("applicationId").asText()).isEqualTo(id(path).toString());
        assertThat(f.path("dataVersion").asInt()).isEqualTo(1);
        assertThat(f.path("state").asText()).isEqualTo("COLLECTING");
        assertThat(f.path("completedRounds").asInt()).isZero();
        assertThat(f.path("processedRounds").asInt()).isZero();
        assertThat(f.path("createdAt").asText()).endsWith("Z");
        assertThat(f.path("facts").isNull()).isTrue();
        assertThat(f.path("dialogue")).isEmpty(); assertThat(f.path("operations")).isEmpty();
        assertThat(body(get(location(first)))).isEqualTo(f);
        replay(first, create(path, 1, k.toUpperCase()));
        error(create(path, 2, k), 409, "IDEMPOTENCY_KEY_CONFLICT");
        var second = create(path, 1, key());
        assertThat(second.statusCode()).isEqualTo(201);
        assertThat(location(second)).isNotEqualTo(location(first));
        assertThat(create(other, 1, k).statusCode()).isEqualTo(201);
        assertThat(get(path).body()).isEqualTo(current.body());
        assertThat(jdbc.queryForList("SELECT * FROM ai_budget")).isEqualTo(budget);
        assertThat(count("ai_extractions", path)).isZero();
        error(get(other + "/fact-attempts/" + f.path("attemptId").asText()), 404, "FACT_ATTEMPT_NOT_FOUND");
        error(get(path + "/fact-attempts/" + key()), 404, "FACT_ATTEMPT_NOT_FOUND");
        String missing = "/api/applications/" + key();
        error(get(missing + "/fact-attempts"), 404, "APPLICATION_NOT_FOUND");
        error(get(missing + "/fact-attempts/" + f.path("attemptId").asText()), 404, "APPLICATION_NOT_FOUND");
        error(create(missing, 1, key()), 404, "APPLICATION_NOT_FOUND");
        // The same UUID is independent of PUT and monthly namespaces.
        assertThat(put(path, 1, "Food", k).statusCode()).isEqualTo(200);
        assertThat(get(location(first)).body()).isEqualTo(first.body());
        String editKey = key();
        var edit = put(path, 1, "Changed", editKey);
        assertThat(edit.statusCode()).isEqualTo(200);
        var list = body(get(path + "/fact-attempts"));
        assertThat(list.size()).isEqualTo(2);
        for (var a : list) {
            assertThat(a.path("state").asText()).isEqualTo("SUPERSEDED");
            assertThat(a.path("dataVersion").asInt()).isEqualTo(1);
            assertThat(a.path("completedRounds").asInt()).isZero();
        }
        var superseded = (ObjectNode) body(get(location(first)));
        superseded.put("state", "COLLECTING"); assertThat(superseded).isEqualTo(f);
        replay(first, create(path, 1, k));
        String staleKey = key();
        error(create(path, 1, staleKey), 409, "DATA_VERSION_CONFLICT");
        var fresh = create(path, 2, staleKey);
        assertThat(fresh.statusCode()).isEqualTo(201);
        assertThat(put(path, 1, "Changed", editKey).body()).isEqualTo(edit.body());
        assertThat(get(location(fresh)).body()).isEqualTo(fresh.body());
        // Monthly uses the same key but no provider call (fail locally before send).
        jdbc.update("UPDATE ai_budget SET limit_usd=0 WHERE id=1");
        try {
            error(send("POST", path + "/ai-extractions", "{\"dataVersion\":2}", "application/json", k),
                    409, "AI_BUDGET_EXCEEDED");
        } finally { jdbc.update("UPDATE ai_budget SET limit_usd=5 WHERE id=1"); }
    }

    @Test void strictParsingRangesAndReusableInvalidKeys() throws Exception {
        String path = application(key()), k = key();
        var saved = create(path, 1, k);
        for (String invalid : List.of("{}", "null", "[]", "{", "{\"dataVersion\":null}",
                "{\"dataVersion\":\"1\"}", "{\"dataVersion\":true}", "{\"dataVersion\":1.0}",
                "{\"dataVersion\":1.5}", "{\"dataVersion\":1,\"dataVersion\":1}",
                "{\"dataVersion\":1,\"sourceText\":\"x\"}", "{\"dataVersion\":1} {}")) {
            String unused = key();
            error(send("POST", path + "/fact-attempts", invalid, "application/json", unused), 400, "INVALID_REQUEST");
            assertThat(create(path, 1, unused).statusCode()).isEqualTo(201);
        }
        for (String n : List.of("0", "-1", "2147483648", "9999999999999999999999999999")) {
            var raw = "{\"dataVersion\":" + n + "}";
            var r = send("POST", path + "/fact-attempts", raw, "application/json", k);
            error(r, 400, "VALIDATION_FAILED");
            assertThat(body(r).path("fieldErrors").get(0).path("field").asText()).isEqualTo("dataVersion");
            String unused = key();
            error(send("POST", path + "/fact-attempts", raw, "application/json", unused), 400, "VALIDATION_FAILED");
            assertThat(create(path, 1, unused).statusCode()).isEqualTo(201);
        }
        replay(saved, create(path, 1, k));
        for (String bad : List.of("bad", "1-1-1-1-1", k + "," + k))
            error(create(path, 1, bad), 400, "INVALID_REQUEST");
        error(send("POST", path + "/fact-attempts", "{\"dataVersion\":1}", "application/json"), 400, "INVALID_REQUEST");
        error(send("POST", path + "/fact-attempts", "{\"dataVersion\":1}", "application/json", k, key()), 400, "INVALID_REQUEST");
        error(send("POST", path + "/fact-attempts", "{}", "text/plain", k), 415, "UNSUPPORTED_MEDIA_TYPE");
        error(create("/api/applications/bad", 1, k), 400, "INVALID_REQUEST");
        error(get(path + "/fact-attempts/bad"), 400, "INVALID_REQUEST");
        error(get("/api/applications/bad/fact-attempts"), 400, "INVALID_REQUEST");
    }

    @Test void orderedHistoryIncludesUuidTieBreaker() throws Exception {
        String path = application(key());
        UUID low = UUID.fromString("11111111-1111-4111-8111-111111111111");
        UUID high = UUID.fromString("ffffffff-ffff-4fff-bfff-ffffffffffff");
        for (UUID a : List.of(high, low)) jdbc.update("""
                INSERT INTO fact_attempts(attempt_id, application_id, data_version, created_at)
                VALUES (?,?,1,'2026-01-01T00:00:00Z')
                """, a, id(path));
        var newest = create(path, 1, key());
        var list = body(get(path + "/fact-attempts"));
        assertThat(list.get(0).path("attemptId").asText()).isEqualTo(low.toString());
        assertThat(list.get(1).path("attemptId").asText()).isEqualTo(high.toString());
        assertThat(list.get(2)).isEqualTo(body(newest));
    }

    @Test void expiredRunningIsReadOnlyAndBlocksOnlyNewCreate() throws Exception {
        String path = application(key()), k = key(), op = key();
        var saved = create(path, 1, k);
        jdbc.update("""
                INSERT INTO ai_extractions(operation_id,application_id,data_version,idempotency_key,mode,status,
                    accounting_status,reserved_usd,created_at) VALUES (?,?,1,?,'REAL','RUNNING','RESERVED',0.604608,
                    clock_timestamp())
                """, UUID.fromString(op), id(path), UUID.fromString(k));
        jdbc.update("UPDATE application_drafts SET ai_status='RUNNING' WHERE id=?", id(path));
        error(put(path, 1, "Blocked", key()), 409, "INVALID_APPLICATION_STATE");
        assertThat(get(location(saved)).body()).isEqualTo(saved.body());
        jdbc.update("UPDATE ai_extractions SET created_at=clock_timestamp()-interval '61 seconds' WHERE operation_id=?", UUID.fromString(op));
        var before = jdbc.queryForList("SELECT * FROM ai_extractions WHERE application_id=?", id(path));
        String unused = key();
        error(create(path, 1, unused), 409, "INVALID_APPLICATION_STATE");
        replay(saved, create(path, 1, k));
        assertThat(get(location(saved)).body()).isEqualTo(saved.body());
        assertThat(body(get(path + "/fact-attempts")).get(0)).isEqualTo(body(saved));
        assertThat(jdbc.queryForList("SELECT * FROM ai_extractions WHERE application_id=?", id(path))).isEqualTo(before);
        assertThat(body(get(path)).path("aiStatus").asText()).isEqualTo("RUNNING");
        assertThat(count("fact_attempts", path)).isEqualTo(1);
        // Existing PUT recovery still works, in its own transaction.
        assertThat(put(path, 1, "Recovered", key()).statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT error_code FROM ai_extractions WHERE operation_id=?", String.class,
                UUID.fromString(op))).isEqualTo("PROCESSING_INTERRUPTED");
        assertThat(create(path, 2, unused).statusCode()).isEqualTo(201);
    }

    void waitForLock() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM pg_stat_activity WHERE datname=current_database()
                    AND wait_event_type='Lock' AND query LIKE '%FROM application_drafts%FOR UPDATE%')
                    """, Boolean.class))) return;
            Thread.onSpinWait();
        }
        fail("No PostgreSQL application lock wait observed");
    }
    void pauseFirstLock(CountDownLatch entered, CountDownLatch release) {
        AtomicInteger calls = new AtomicInteger();
        doAnswer(i -> {
            Object result = i.callRealMethod();
            if (calls.getAndIncrement() == 0) {
                entered.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Test latch expired");
            }
            return result;
        }).when(applications).lock(any());
    }
    @Test void concurrentSameAndDifferentKeysSerializeWithoutDuplicates() throws Exception {
        for (boolean same : List.of(true, false)) {
            String path = application(key()), k = key();
            var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
            pauseFirstLock(entered, release);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var first = pool.submit(() -> create(path, 1, k));
                try {
                    assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                    var second = pool.submit(() -> create(path, 1, same ? k : key()));
                    waitForLock(); release.countDown();
                    var a = first.get(10, TimeUnit.SECONDS); var b = second.get(10, TimeUnit.SECONDS);
                    assertThat(a.statusCode()).isEqualTo(201); assertThat(b.statusCode()).isEqualTo(201);
                    if (same) replay(a, b); else assertThat(a.body()).isNotEqualTo(b.body());
                    assertThat(count("fact_attempts", path)).isEqualTo(same ? 1 : 2);
                    assertThat(count("fact_attempt_creation_results", path)).isEqualTo(same ? 1 : 2);
                } finally { release.countDown(); }
            } finally { reset(applications); }
        }
    }
    @Test void createAndPutBothCommitOrdersAreDeterministic() throws Exception {
        for (boolean createFirst : List.of(true, false)) {
            String path = application(key()), createKey = key();
            var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
            pauseFirstLock(entered, release);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var first = pool.submit(() -> createFirst ? create(path, 1, createKey) : put(path, 1, "Changed", key()));
                try {
                    assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                    var second = pool.submit(() -> createFirst ? put(path, 1, "Changed", key()) : create(path, 1, createKey));
                    waitForLock(); release.countDown();
                    var a = first.get(10, TimeUnit.SECONDS); var b = second.get(10, TimeUnit.SECONDS);
                    if (createFirst) {
                        assertThat(a.statusCode()).isEqualTo(201); assertThat(b.statusCode()).isEqualTo(200);
                        assertThat(body(get(location(a))).path("state").asText()).isEqualTo("SUPERSEDED");
                        replay(a, create(path, 1, createKey));
                    } else {
                        assertThat(a.statusCode()).isEqualTo(200); error(b, 409, "DATA_VERSION_CONFLICT");
                        assertThat(count("fact_attempts", path)).isZero();
                        assertThat(count("fact_attempt_creation_results", path)).isZero();
                        assertThat(create(path, 2, createKey).statusCode()).isEqualTo(201);
                    }
                } finally { release.countDown(); }
            } finally { reset(applications); }
        }
    }

    @Test void collectionUsesOneSnapshotDuringPut() throws Exception {
        String path = application(key());
        create(path, 1, key()); create(path, 1, key());
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        doAnswer(i -> {
            Object result = i.callRealMethod();
            if (calls.getAndIncrement() == 0) {
                entered.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Test latch expired");
            }
            return result;
        }).when(applications).find(eq(id(path)));
        try (var pool = Executors.newSingleThreadExecutor()) {
            var read = pool.submit(() -> get(path + "/fact-attempts"));
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(put(path, 1, "Changed", key()).statusCode()).isEqualTo(200);
            } finally { release.countDown(); }
            for (var a : body(read.get(10, TimeUnit.SECONDS))) assertThat(a.path("state").asText()).isEqualTo("COLLECTING");
        } finally { reset(applications); }
        for (var a : body(get(path + "/fact-attempts"))) assertThat(a.path("state").asText()).isEqualTo("SUPERSEDED");
    }

    @Test void deferredCommitFailuresRollbackCreateAndPutAndAllowKeyReuse() throws Exception {
        String path = application(key()), k = key();
        installCommitFailure("fact_attempt_creation_results", path);
        try {
            error(create(path, 1, k), 500, "INTERNAL_ERROR");
            assertThat(count("fact_attempts", path)).isZero();
            assertThat(count("fact_attempt_creation_results", path)).isZero();
        } finally { removeCommitFailure("fact_attempt_creation_results"); }
        var first = create(path, 1, k); var second = create(path, 1, key());
        assertThat(first.statusCode()).isEqualTo(201);
        String editKey = key();
        installCommitFailure("application_edit_keys", path);
        try {
            error(put(path, 1, "Changed", editKey), 500, "INTERNAL_ERROR");
            assertThat(get(location(first)).body()).isEqualTo(first.body());
            assertThat(get(location(second)).body()).isEqualTo(second.body());
            assertThat(body(get(path)).path("dataVersion").asInt()).isEqualTo(1);
            assertThat(count("application_edit_keys", path)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM application_versions WHERE id=?", Integer.class, id(path))).isEqualTo(1);
        } finally { removeCommitFailure("application_edit_keys"); }
        assertThat(put(path, 1, "Changed", editKey).statusCode()).isEqualTo(200);
        replay(first, create(path, 1, k));
    }
    void installCommitFailure(String table, String path) {
        jdbc.execute("CREATE FUNCTION task012_fail_commit() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
                + "IF NEW.application_id='" + id(path) + "'::uuid THEN RAISE EXCEPTION 'Test commit failure'; END IF; RETURN NEW; END; $$");
        jdbc.execute("CREATE CONSTRAINT TRIGGER task012_commit_failure AFTER INSERT ON " + table
                + " DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION task012_fail_commit()");
    }
    void removeCommitFailure(String table) {
        jdbc.execute("DROP TRIGGER task012_commit_failure ON " + table);
        jdbc.execute("DROP FUNCTION task012_fail_commit()");
    }

    @Test void rejectedPutAndWriteRollbackPreserveAttemptHistory() throws Exception {
        String path = application(key()), k = key();
        var saved = create(path, 1, key());
        error(put(path, 2, "Changed", k), 409, "DATA_VERSION_CONFLICT");
        error(send("PUT", path, "{}", "application/json", k), 400, "VALIDATION_FAILED");
        assertThat(put(path, 1, "Food", k).statusCode()).isEqualTo(200);
        error(put(path, 1, "Other", k), 409, "IDEMPOTENCY_KEY_CONFLICT");
        assertThat(get(location(saved)).body()).isEqualTo(saved.body());
        doAnswer(i -> { i.callRealMethod(); throw new IllegalStateException("Test failure after supersession"); })
                .when(applications).supersedeFactAttempts(any());
        String failed = key();
        try { error(put(path, 1, "Changed", failed), 500, "INTERNAL_ERROR"); }
        finally { reset(applications); }
        assertThat(get(location(saved)).body()).isEqualTo(saved.body());
        assertThat(put(path, 1, "Changed", failed).statusCode()).isEqualTo(200);
    }

    @Test void boundedLockWaitReturnsInProgressWithoutRetainingKey() throws Exception {
        String path = application(key()), k = key();
        try (var c = java.sql.DriverManager.getConnection(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword())) {
            c.setAutoCommit(false);
            try (var s = c.prepareStatement("SELECT id FROM application_drafts WHERE id=? FOR UPDATE")) {
                s.setObject(1, id(path)); s.executeQuery().close();
            }
            long start = System.nanoTime();
            error(create(path, 1, k), 409, "OPERATION_IN_PROGRESS");
            assertThat(Duration.ofNanos(System.nanoTime()-start)).isLessThan(Duration.ofSeconds(10));
            assertThat(count("fact_attempts", path)).isZero();
            assertThat(count("fact_attempt_creation_results", path)).isZero();
            c.rollback();
        }
        assertThat(create(path, 1, k).statusCode()).isEqualTo(201);
    }

    @Test void creationAndReadsDoNotAcquireBudgetLock() throws Exception {
        String path = application(key());
        try (var c = java.sql.DriverManager.getConnection(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword())) {
            c.setAutoCommit(false);
            try (var s = c.prepareStatement("SELECT * FROM ai_budget WHERE id=1 FOR UPDATE")) { s.executeQuery().close(); }
            var saved = create(path, 1, key());
            assertThat(saved.statusCode()).isEqualTo(201);
            assertThat(get(location(saved)).body()).isEqualTo(saved.body());
            assertThat(body(get(path + "/fact-attempts")).size()).isEqualTo(1);
            c.rollback();
        }
    }

    @Test void databaseGuardsIdentityTransitionsCountersAndReferences() throws Exception {
        String path = application(key()); var saved = create(path, 1, key()); UUID attempt = UUID.fromString(body(saved).path("attemptId").asText());
        for (String assignment : List.of("data_version=2", "created_at=clock_timestamp()", "completed_rounds=6",
                "processed_rounds=1", "state='CONFIRMED'", "application_id='"+key()+"'")) {
            assertThatThrownBy(() -> jdbc.update("UPDATE fact_attempts SET " + assignment + " WHERE attempt_id=?", attempt))
                    .isInstanceOf(org.springframework.dao.DataAccessException.class);
        }
        assertThatThrownBy(() -> jdbc.update("DELETE FROM fact_attempts WHERE attempt_id=?", attempt))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE fact_attempt_creation_results SET response_body='{}' WHERE attempt_id=?", attempt))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(put(path, 1, "Changed", key()).statusCode()).isEqualTo(200);
        assertThatThrownBy(() -> jdbc.update("UPDATE fact_attempts SET state='COLLECTING' WHERE attempt_id=?", attempt))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO fact_attempts(attempt_id,application_id,data_version) VALUES (?,?,99)", UUID.randomUUID(), id(path)))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }
}
