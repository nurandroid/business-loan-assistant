package com.nurlan.loanassistant.facts;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class FactAttemptRepository {
    private final JdbcTemplate jdbc;
    public FactAttemptRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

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

    public List<FactAttempt> list(UUID id) {
        return jdbc.query("SELECT * FROM fact_attempts WHERE application_id = ? ORDER BY created_at, attempt_id",
                this::map, id);
    }

    private FactAttempt map(ResultSet r, int n) throws SQLException {
        return new FactAttempt(r.getObject("attempt_id", UUID.class), r.getObject("application_id", UUID.class),
                r.getInt("data_version"), r.getObject("created_at", OffsetDateTime.class).toInstant(),
                r.getString("state"), r.getInt("completed_rounds"), r.getInt("processed_rounds"),
                List.of(), null, List.of());
    }
}
