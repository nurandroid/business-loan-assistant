package com.nurlan.loanassistant.ai;

import com.nurlan.loanassistant.application.ApiException;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AiExtractionRepository {
    private final JdbcTemplate jdbc;
    public AiExtractionRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void lockApplication(UUID id) {
        jdbc.execute("SET LOCAL lock_timeout = '3s'");
        try {
            if (jdbc.query("SELECT id FROM application_drafts WHERE id = ? FOR UPDATE", (r, n) -> r.getObject(1), id).isEmpty())
                throw new ApiException(HttpStatus.NOT_FOUND, "APPLICATION_NOT_FOUND", "Application was not found");
        } catch (org.springframework.dao.DataAccessException ex) {
            for (Throwable cause = ex; cause != null; cause = cause.getCause())
                if (cause instanceof SQLException sql && "55P03".equals(sql.getSQLState()))
                    throw new ApiException(HttpStatus.CONFLICT, "OPERATION_IN_PROGRESS", "Operation is in progress");
            throw ex;
        }
    }

    public BigDecimal lockBudget() {
        return jdbc.queryForObject("SELECT limit_usd FROM ai_budget WHERE id = 1 FOR UPDATE", BigDecimal.class);
    }

    public BigDecimal usedBudget() {
        return jdbc.queryForObject("SELECT COALESCE(sum(CASE WHEN accounting_status = 'SETTLED' THEN estimated_usd ELSE reserved_usd END),0) FROM ai_extractions WHERE mode = 'REAL'", BigDecimal.class);
    }

    public Optional<AiExtractionOperation> byKey(UUID id, UUID key) {
        return jdbc.query("SELECT * FROM ai_extractions WHERE application_id = ? AND idempotency_key = ? AND purpose = 'MONTHLY_REVENUE_EXTRACTION'", this::map, id, key).stream().findFirst();
    }

    public Optional<AiExtractionOperation> byId(UUID id, UUID operationId) {
        return jdbc.query("SELECT * FROM ai_extractions WHERE application_id = ? AND operation_id = ? AND purpose = 'MONTHLY_REVENUE_EXTRACTION'", this::map, id, operationId).stream().findFirst();
    }

    public Optional<AiExtractionOperation> running(UUID id) {
        return jdbc.query("SELECT * FROM ai_extractions WHERE application_id = ? AND status = 'RUNNING'", this::map, id).stream().findFirst();
    }

    public boolean expired(UUID operationId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT clock_timestamp() >= created_at + interval '60 seconds' FROM ai_extractions WHERE operation_id = ?", Boolean.class, operationId));
    }

    public void insert(UUID operationId, UUID id, int version, UUID key, String mode, BigDecimal reserve) {
        boolean real = "REAL".equals(mode);
        jdbc.update("""
                INSERT INTO ai_extractions (operation_id, application_id, data_version, idempotency_key,
                    mode, status, accounting_status, reserved_usd, pricing_version,
                    input_usd_per_million, output_usd_per_million, model, instruction_version, schema_version, sends)
                VALUES (?, ?, ?, ?, ?, 'RUNNING', ?, ?, ?, ?, ?, ?, ?, ?, 0)
                """, operationId, id, version, key, mode, real ? "RESERVED" : "NOT_APPLICABLE", reserve,
                real ? "gpt-5.4-mini-standard-2026-11-14" : null,
                real ? new BigDecimal("0.750000") : null, real ? new BigDecimal("4.500000") : null,
                real ? OpenAiMonthlyRevenueExtractor.MODEL : null,
                real ? OpenAiMonthlyRevenueExtractor.INSTRUCTION_VERSION : null,
                real ? OpenAiMonthlyRevenueExtractor.SCHEMA_VERSION : null);
        jdbc.update("UPDATE application_drafts SET ai_status = 'RUNNING' WHERE id = ?", id);
    }

    public boolean finish(UUID id, UUID operationId, String status, AiExtractionOperation.Result result,
            AiExtractionOperation.Error error, ExtractionMetadata metadata, String accounting, BigDecimal estimate,
            boolean expired) {
        int changed = jdbc.update("""
                UPDATE ai_extractions SET status = ?, completed_at = clock_timestamp(),
                    duration_millis = ?, revenue_rub = ?, evidence = ?, error_code = ?, error_message = ?,
                    model = COALESCE(?, model), instruction_version = COALESCE(?, instruction_version),
                    schema_version = COALESCE(?, schema_version), sends = ?, input_tokens = ?, output_tokens = ?,
                    accounting_status = ?, estimated_usd = ? WHERE operation_id = ? AND status = 'RUNNING'
                    AND (CASE WHEN ? THEN clock_timestamp() >= created_at + interval '60 seconds'
                              ELSE clock_timestamp() < created_at + interval '60 seconds' END)
                """, status, metadata == null ? null : metadata.duration().toMillis(),
                result == null ? null : result.monthlyRevenueRub(), result == null ? null : result.evidence(),
                error == null ? null : error.code(), error == null ? null : error.message(),
                metadata == null ? null : metadata.model(), metadata == null ? null : metadata.instructionVersion(),
                metadata == null ? null : metadata.schemaVersion(), metadata == null ? null : metadata.sends(),
                metadata == null ? null : metadata.inputTokens(), metadata == null ? null : metadata.outputTokens(),
                accounting, estimate, operationId, expired);
        if (changed == 0) return false;
        jdbc.update("UPDATE application_drafts SET ai_status = 'IDLE' WHERE id = ?", id);
        return true;
    }

    private AiExtractionOperation map(ResultSet r, int n) throws SQLException {
        String status = r.getString("status");
        AiExtractionOperation.Result result = "MONTHLY_REVENUE_EXTRACTION".equals(r.getString("purpose")) && "SUCCEEDED".equals(status)
                ? new AiExtractionOperation.Result(r.getBigDecimal("revenue_rub"), r.getString("evidence")) : null;
        AiExtractionOperation.Error error = "FAILED".equals(status)
                ? new AiExtractionOperation.Error(r.getString("error_code"), r.getString("error_message")) : null;
        return new AiExtractionOperation(r.getObject("operation_id", UUID.class), r.getObject("application_id", UUID.class),
                r.getInt("data_version"), r.getString("purpose"), r.getString("mode"), status,
                r.getObject("created_at", OffsetDateTime.class).toInstant(),
                r.getObject("completed_at") == null ? null : r.getObject("completed_at", OffsetDateTime.class).toInstant(),
                (Long) r.getObject("duration_millis"), result, error,
                new AiExtractionOperation.Metadata(r.getString("model"), r.getString("instruction_version"),
                        r.getString("schema_version"), (Integer) r.getObject("sends"),
                        (Long) r.getObject("input_tokens"), (Long) r.getObject("output_tokens")),
                new AiExtractionOperation.Cost(r.getString("accounting_status"), r.getBigDecimal("reserved_usd"),
                        r.getBigDecimal("estimated_usd"), r.getString("pricing_version"),
                        r.getBigDecimal("input_usd_per_million"), r.getBigDecimal("output_usd_per_million")));
    }
}
