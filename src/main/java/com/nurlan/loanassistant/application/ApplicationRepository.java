package com.nurlan.loanassistant.application;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.http.HttpStatus;

@Repository
public class ApplicationRepository {
    private final JdbcTemplate jdbc;
    public ApplicationRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public boolean reserve(UUID key, UUID id) {
        // Only the unique-key INSERT has a short lock timeout; reset for subsequent SQL.
        jdbc.execute("SET LOCAL lock_timeout = '10ms'");
        try {
            return jdbc.update("""
                    INSERT INTO application_creation_keys (idempotency_key, application_id)
                    VALUES (?, ?) ON CONFLICT (idempotency_key) DO NOTHING
                    """, key, id) == 1;
        } catch (DataAccessException ex) {
            for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
                if (cause instanceof SQLException sql && "55P03".equals(sql.getSQLState())) {
                    throw new ApiException(HttpStatus.CONFLICT, "OPERATION_IN_PROGRESS", "Operation is in progress");
                }
            }
            throw ex;
        }
    }

    public void resetLockTimeout() { jdbc.execute("SET LOCAL lock_timeout = '0'"); }

    public void insert(UUID id, CreateApplicationRequest input) {
        jdbc.update("""
                INSERT INTO application_drafts (id, business_name, industry, business_age_months,
                    requested_amount, term_months, loan_purpose, business_description, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, date_trunc('microseconds', CURRENT_TIMESTAMP))
                """, id, input.businessName(), input.industry(), input.businessAgeMonths(),
                input.requestedAmount(), input.termMonths(), input.loanPurpose(), input.businessDescription());
    }

    public Optional<ApplicationDraft> find(UUID id) {
        return jdbc.query("SELECT * FROM application_drafts WHERE id = ?", this::map, id).stream().findFirst();
    }

    public ApplicationDraft findByKey(UUID key) {
        return jdbc.queryForObject("""
                SELECT a.* FROM application_drafts a JOIN application_creation_keys k
                ON a.id = k.application_id WHERE k.idempotency_key = ?
                """, this::map, key);
    }

    private ApplicationDraft map(ResultSet row, int index) throws SQLException {
        return new ApplicationDraft(row.getObject("id", UUID.class), row.getInt("data_version"),
                row.getString("lifecycle_status"), row.getString("ai_status"), row.getString("ai_verdict"),
                row.getString("currency"), row.getString("business_name"), row.getString("industry"),
                row.getInt("business_age_months"), row.getBigDecimal("requested_amount"), row.getInt("term_months"),
                row.getString("loan_purpose"), row.getString("business_description"),
                row.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}
