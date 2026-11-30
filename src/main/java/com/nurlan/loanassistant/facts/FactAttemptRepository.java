package com.nurlan.loanassistant.facts;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nurlan.loanassistant.ai.BusinessFacts;
import com.nurlan.loanassistant.ai.FactModelResult;
import com.nurlan.loanassistant.ai.AiExtractionOperation;

@Repository
public class FactAttemptRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public FactAttemptRepository(JdbcTemplate jdbc, ObjectMapper json) { this.jdbc = jdbc; this.json = json; }
    private <T> T decode(String value, Class<T> type) throws SQLException {
        if (value == null) return null;
        try { return json.readValue(value, type); }
        catch (java.io.IOException ex) { throw new SQLException("Invalid saved fact result", ex); }
    }

    public record Creation(int dataVersion, int status, String location, String body) {}

    public Optional<Creation> byKey(UUID id, UUID key) {
        return jdbc.query("""
                SELECT * FROM fact_attempt_creation_results WHERE application_id = ? AND idempotency_key = ?
                """, (r, n) -> new Creation(r.getInt("data_version"), r.getInt("response_status"),
                        r.getString("response_location"), r.getString("response_body")), id, key).stream().findFirst();
    }

    public FactAttempt insert(UUID id, int version) {
        return jdbc.queryForObject("""
                INSERT INTO fact_attempts(attempt_id, application_id, data_version) VALUES (?, ?, ?) RETURNING *
                """, this::map, UUID.randomUUID(), id, version);
    }

    public void saveCreation(UUID id, UUID key, FactAttempt attempt, String body) {
        jdbc.update("""
                INSERT INTO fact_attempt_creation_results(application_id, idempotency_key, data_version,
                    attempt_id, response_status, response_location, response_body)
                VALUES (?, ?, ?, ?, 201, ?, ?)
                """, id, key, attempt.dataVersion(), attempt.attemptId(),
                "/api/applications/" + id + "/fact-attempts/" + attempt.attemptId(), body);
    }

    public Optional<FactAttempt> find(UUID id, UUID attemptId) {
        return jdbc.query("SELECT * FROM fact_attempts WHERE application_id = ? AND attempt_id = ?",
                this::map, id, attemptId).stream().findFirst();
    }

    /**
     * Lists the attempts of an application with a constant number of reads, whatever the number of attempts: one for the
     * attempts, one for all their dialogues, one for all their operation histories and, only when an attempt is
     * CONFIRMED, one for the confirmations. Response fields, per-attempt ordering and representations equal {@link #map}.
     */
    public List<FactAttempt> list(UUID id) {
        record Head(UUID attemptId, int dataVersion, java.time.Instant createdAt, String state, int completedRounds,
                int processedRounds, BusinessFacts facts) {}
        List<Head> heads = jdbc.query("SELECT * FROM fact_attempts WHERE application_id = ? ORDER BY created_at, attempt_id",
                (r, n) -> new Head(r.getObject("attempt_id", UUID.class), r.getInt("data_version"),
                        r.getObject("created_at", OffsetDateTime.class).toInstant(), r.getString("state"),
                        r.getInt("completed_rounds"), r.getInt("processed_rounds"), decode(r.getString("facts"), BusinessFacts.class)), id);
        if (heads.isEmpty()) return List.of();
        Map<UUID, List<FactAttempt.DialogueEntry>> dialogues = new HashMap<>();
        jdbc.query("""
                SELECT q.*,a.original_answer,a.accepted_at FROM fact_questions q LEFT JOIN fact_answers a
                USING(application_id,attempt_id,round) WHERE q.application_id=? ORDER BY q.attempt_id, round
                """, (RowCallbackHandler) q -> dialogues.computeIfAbsent(q.getObject("attempt_id", UUID.class), k -> new ArrayList<>())
                        .add(dialogueEntry(q)), id);
        Map<UUID, List<FactAttempt.OperationView>> histories = new HashMap<>();
        jdbc.query("SELECT * FROM ai_extractions WHERE application_id=? AND attempt_id IS NOT NULL ORDER BY created_at,operation_id",
                (RowCallbackHandler) o -> {
                    UUID attempt = o.getObject("attempt_id", UUID.class);
                    histories.computeIfAbsent(attempt, k -> new ArrayList<>()).add(operationView(o, id, attempt));
                }, id);
        Map<UUID, UUID> confirmations = new HashMap<>();
        if (heads.stream().anyMatch(h -> "CONFIRMED".equals(h.state()))) {
            jdbc.query("SELECT attempt_id, confirmation_id FROM fact_confirmations c WHERE application_id=? AND to_jsonb(c)->>'supersedes_confirmation_id' IS NULL",
                    (RowCallbackHandler) c -> confirmations.putIfAbsent(c.getObject(1, UUID.class), c.getObject(2, UUID.class)), id);
        }
        List<FactAttempt> result = new ArrayList<>(heads.size());
        for (Head h : heads) {
            result.add(new FactAttempt(h.attemptId(), id, h.dataVersion(), h.createdAt(), h.state(), h.completedRounds(), h.processedRounds(),
                    dialogues.getOrDefault(h.attemptId(), List.of()), h.facts(),
                    histories.getOrDefault(h.attemptId(), List.of()),
                    "CONFIRMED".equals(h.state()) ? confirmations.get(h.attemptId()) : null));
        }
        return result;
    }

    private static FactAttempt.DialogueEntry dialogueEntry(ResultSet q) throws SQLException {
        return new FactAttempt.DialogueEntry(new FactAttempt.Question(
                q.getObject("question_id", UUID.class), q.getInt("round"), q.getString("question")),
                q.getObject("operation_id", UUID.class), q.getString("original_answer") == null ? null :
                new FactAttempt.Answer(q.getString("original_answer"), q.getObject("accepted_at", OffsetDateTime.class).toInstant()));
    }

    private FactAttempt.OperationView operationView(ResultSet o, UUID app, UUID attempt) throws SQLException {
        return new FactAttempt.OperationView(o.getObject("operation_id", UUID.class),app,attempt,o.getInt("data_version"),
                o.getString("purpose"),o.getInt("expected_round"),o.getString("mode"),o.getString("status"),
                o.getObject("created_at",OffsetDateTime.class).toInstant(),o.getObject("completed_at") == null ? null :
                o.getObject("completed_at",OffsetDateTime.class).toInstant(),decode(o.getString("fact_result"),FactModelResult.class),
                o.getString("error_code") == null ? null : new AiExtractionOperation.Error(o.getString("error_code"),o.getString("error_message")),
                new AiExtractionOperation.Metadata(o.getString("model"),o.getString("instruction_version"),o.getString("schema_version"),
                    (Integer)o.getObject("sends"),(Long)o.getObject("input_tokens"),(Long)o.getObject("output_tokens")),
                new AiExtractionOperation.Cost(o.getString("accounting_status"),o.getBigDecimal("reserved_usd"),o.getBigDecimal("estimated_usd"),
                    o.getString("pricing_version"),o.getBigDecimal("input_usd_per_million"),o.getBigDecimal("output_usd_per_million")));
    }

    private FactAttempt map(ResultSet r, int n) throws SQLException {
        UUID app = r.getObject("application_id", UUID.class), attempt = r.getObject("attempt_id", UUID.class);
        var dialogue = jdbc.query("""
                SELECT q.*,a.original_answer,a.accepted_at FROM fact_questions q LEFT JOIN fact_answers a
                USING(application_id,attempt_id,round) WHERE q.application_id=? AND q.attempt_id=? ORDER BY round
                """, (q,i) -> dialogueEntry(q), app,attempt);
        var history = jdbc.query("SELECT * FROM ai_extractions WHERE application_id=? AND attempt_id=? ORDER BY created_at,operation_id",
                (o,i) -> operationView(o, app, attempt),app,attempt);
        return new FactAttempt(r.getObject("attempt_id", UUID.class), r.getObject("application_id", UUID.class),
                r.getInt("data_version"), r.getObject("created_at", OffsetDateTime.class).toInstant(),
                r.getString("state"), r.getInt("completed_rounds"), r.getInt("processed_rounds"),
                dialogue, decode(r.getString("facts"), BusinessFacts.class), history,
                !"CONFIRMED".equals(r.getString("state")) ? null : jdbc.query("SELECT confirmation_id FROM fact_confirmations c WHERE application_id=? AND attempt_id=? AND to_jsonb(c)->>'supersedes_confirmation_id' IS NULL", (c,i)->c.getObject(1,UUID.class),app,attempt).stream().findFirst().orElse(null));
    }
}
